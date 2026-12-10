package com.neo.novastream.data

import com.neo.novastream.data.JsonUtil.arr
import com.neo.novastream.data.JsonUtil.bool
import com.neo.novastream.data.JsonUtil.double
import com.neo.novastream.data.JsonUtil.firstStr
import com.neo.novastream.data.JsonUtil.int
import com.neo.novastream.data.JsonUtil.long
import com.neo.novastream.data.JsonUtil.obj
import com.neo.novastream.data.JsonUtil.str
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedReader
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.File
import java.io.PushbackInputStream
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

class ApiException(message: String) : Exception(message)

/**
 * Xtream Codes player_api.php client + M3U playlist parser.
 * Credentials are only ever sent to the server the user entered, and are never logged.
 */
class XtreamApi(private val userAgent: String) {

    private val client = OkHttpClient.Builder()
        // Catalog sections + categories download concurrently (v1.2.60):
        // allow enough parallel calls to one host and keep connections
        // warm for reuse. No manual Accept-Encoding anywhere — OkHttp
        // negotiates and transparently gunzips on its own.
        .dispatcher(Dispatcher().apply {
            maxRequests = 16
            maxRequestsPerHost = 8
        })
        .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .followRedirects(true)
        // Never let an https server downgrade credential-bearing URLs to http.
        .followSslRedirects(false)
        .callTimeout(600, TimeUnit.SECONDS)
        .build()

    companion object {
        // Small endpoints (auth/EPG/detail) stay tightly capped; catalog
        // sections stream and get a much larger ceiling.
        private const val MAX_BODY_BYTES = 16L * 1024 * 1024
        private const val MAX_CATALOG_BYTES = 256L * 1024 * 1024
        private const val MAX_LEGACY_BYTES = 128L * 1024 * 1024

        /** Normalize a user-entered server into scheme://host[:port] with no trailing slash. */
        fun normalizeServer(raw: String): String {
            var s = raw.trim().trimEnd('/')
            if (s.isEmpty()) return ""
            if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) {
                s = "http://$s"
            }
            // Strip any path the user pasted (e.g. /player_api.php or /c/)
            val url = s.toHttpUrlOrNull() ?: return s
            val portPart = if ((url.scheme == "http" && url.port != 80) ||
                (url.scheme == "https" && url.port != 443)
            ) ":${url.port}" else ""
            val host = if (url.host.contains(':')) "[${url.host}]" else url.host
            return "${url.scheme}://$host$portPart"
        }

        fun liveUrl(profile: Profile, password: String, streamId: String, format: StreamFormat): String {
            val ext = if (format == StreamFormat.TS) "ts" else "m3u8"
            return "${normalizeServer(profile.server)}/live/${enc(profile.username)}/${enc(password)}/${enc(streamId)}.$ext"
        }

        fun movieUrl(profile: Profile, password: String, streamId: String, ext: String): String =
            "${normalizeServer(profile.server)}/movie/${enc(profile.username)}/${enc(password)}/${enc(streamId)}.${safeExt(ext)}"

        fun episodeUrl(profile: Profile, password: String, episodeId: String, ext: String): String =
            "${normalizeServer(profile.server)}/series/${enc(profile.username)}/${enc(password)}/${enc(episodeId)}.${safeExt(ext)}"

        /** Server-supplied container extension, sanitized for URL/path use. */
        fun safeExt(ext: String): String =
            ext.lowercase().filter { it.isLetterOrDigit() }.take(5).ifBlank { "mp4" }

        /** Catch-up (timeshift) URL for archive channels. */
        fun timeshiftUrl(
            profile: Profile,
            password: String,
            streamId: String,
            startEpochSec: Long,
            durationMinutes: Int,
        ): String {
            val fmt = SimpleDateFormat("yyyy-MM-dd:HH-mm", Locale.US)
            fmt.timeZone = TimeZone.getDefault()
            val start = fmt.format(Date(startEpochSec * 1000))
            return "${normalizeServer(profile.server)}/timeshift/${enc(profile.username)}/${enc(password)}/$durationMinutes/$start/${enc(streamId)}.ts"
        }

        private fun enc(s: String): String =
            URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    }

    private suspend fun getText(url: String, label: String = "Server"): String =
        withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "application/json, text/plain, */*")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw ApiException(
                    "$label: server returned HTTP ${response.code} " +
                        "(content-type ${response.header("Content-Type") ?: "unknown"})"
                )
            }
            val body = response.body ?: return@use ""
            if (body.contentLength() > MAX_BODY_BYTES) {
                throw ApiException("Server response is too large")
            }
            // Stream with a hard cap so a broken/huge catalog can't OOM the app.
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            maybeDecompress(body.byteStream(), response.header("Content-Encoding"))
                .use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    if (out.size() > MAX_BODY_BYTES) {
                        throw ApiException("Server response is too large")
                    }
                }
            }
            out.toString(Charsets.UTF_8.name())
        }
    }

    /**
     * OkHttp transparently gunzips ONLY when we do not set Accept-Encoding
     * ourselves (v1.2.1 set it manually, so gzipped catalogs reached the
     * parser as binary and login appeared broken). Never set that header;
     * still detect gzip/deflate magic here for double-compressed or
     * mislabelled responses.
     */
    internal fun maybeDecompress(input: InputStream, contentEncoding: String?): InputStream {
        val pushback = PushbackInputStream(input, 2)
        val b1 = pushback.read()
        val b2 = pushback.read()
        if (b2 != -1) pushback.unread(b2)
        if (b1 != -1) pushback.unread(b1)
        return when {
            b1 == 0x1F && b2 == 0x8B -> GZIPInputStream(pushback, 64 * 1024)
            contentEncoding?.contains("deflate", true) == true ->
                InflaterInputStream(pushback)
            else -> pushback
        }
    }

    private fun firstCharClass(text: String): String {
        val t = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        if (t.isEmpty()) return "empty body"
        val c = t[0]
        return when {
            c == '<' -> "HTML ('<')"
            c.code < 0x20 || c.code == 0x7F -> "binary/control byte 0x${c.code.toString(16)}"
            c.isLetter() -> "text ('$c…')"
            else -> "'$c'"
        }
    }

    /** Counts bytes as they pass and enforces a hard ceiling + cancellation. */
    private class CountingInputStream(
        input: InputStream,
        private val maxBytes: Long,
        private val job: Job?,
        private val onBytes: (Long) -> Unit,
    ) : FilterInputStream(input) {
        var total: Long = 0
            private set
        private var lastReported = 0L

        private fun account(read: Int) {
            if (read <= 0) return
            if (job?.isCancelled == true) throw CancellationException("Catalog load cancelled")
            total += read
            if (total > maxBytes) throw ApiException("Server response is too large")
            // Throttle progress callbacks: every ~256 KB is plenty smooth.
            if (total - lastReported >= 256 * 1024) {
                lastReported = total
                onBytes(total)
            }
        }

        override fun read(): Int = super.read().also { if (it >= 0) account(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int =
            super.read(b, off, len).also { account(it) }
    }

    /**
     * GET [url] and hand the response body stream to [parser] without ever
     * materialising it as a String/tree. [onBytes] receives
     * (received, totalOrMinusOne) as data arrives.
     */
    private suspend fun <T> getParsed(
        url: String,
        label: String = "Catalog",
        onBytes: (received: Long, total: Long) -> Unit = { _, _ -> },
        parser: (InputStream) -> T,
    ): T = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "application/json, text/plain, */*")
            .build()
        val call = client.newCall(request)
        val job = currentCoroutineContext()[Job]
        val cancelHandle = job?.invokeOnCompletion { cause ->
            if (cause is CancellationException) call.cancel()
        }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw ApiException(
                        "$label: server returned HTTP ${response.code} " +
                            "(content-type ${response.header("Content-Type") ?: "unknown"})"
                    )
                }
                val body = response.body
                    ?: throw ApiException("$label: empty response from server")
                val total = body.contentLength()
                if (total > MAX_CATALOG_BYTES) {
                    throw ApiException("Server response is too large")
                }
                onBytes(0L, total)
                val counting = CountingInputStream(
                    maybeDecompress(body.byteStream(), response.header("Content-Encoding")),
                    MAX_CATALOG_BYTES, job,
                ) { received -> onBytes(received, total) }
                val result = try {
                    parser(counting)
                } catch (e: InvalidCatalogDataException) {
                    throw ApiException(
                        "$label: server did not return valid data " +
                            "(HTTP ${response.code}, content-type " +
                            "${response.header("Content-Type") ?: "unknown"}, " +
                            "starts with ${e.firstCharClass})"
                    )
                }
                onBytes(counting.total, if (total > 0) total else counting.total)
                result
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            if (job?.isCancelled == true) throw CancellationException("Catalog load cancelled")
            throw e
        } finally {
            cancelHandle?.dispose()
        }
    }

    /**
     * Legacy tolerant-parser fallback: stream the section to a temp file
     * (memory-guarded), then parse with the old JsonElement parser that
     * handled Mohammed's server in v1.1.0. Only used if streaming fails
     * or returns empty for a non-empty body.
     */
    private suspend fun <T> getLegacyParsed(
        url: String,
        label: String,
        onBytes: (received: Long, total: Long) -> Unit = { _, _ -> },
        parser: (JsonElement) -> T,
    ): T {
        val tmp = withContext(Dispatchers.IO) {
            File.createTempFile("streamora-legacy-", ".json")
        }
        try {
            getParsed(url, label, onBytes = onBytes) { input ->
                tmp.outputStream().buffered(128 * 1024).use { out ->
                    input.copyTo(out, 128 * 1024)
                }
            }
            if (tmp.length() > MAX_LEGACY_BYTES) {
                throw ApiException(
                    "$label: response too large for fallback parser " +
                        "(${tmp.length() / (1024 * 1024)} MB)"
                )
            }
            val text = withContext(Dispatchers.IO) { tmp.readText(Charsets.UTF_8) }
            val root = withContext(Dispatchers.Default) { JsonUtil.parseOrNull(text) }
                ?: throw ApiException(
                    "$label: server did not return valid data " +
                        "(starts with ${firstCharClass(text)})"
                )
            return withContext(Dispatchers.Default) { parser(root) }
        } finally {
            runCatching { tmp.delete() }
        }
    }

    /** Extract the item array from any legacy top-level shape. */
    internal fun legacyArray(root: JsonElement): JsonArray = when (root) {
        is JsonArray -> root
        is JsonObject -> {
            val wrapperKeys = listOf(
                "data", "results", "result", "streams", "categories", "items",
                "list", "channels", "movies", "series", "live", "vod", "content",
            )
            val wrapped = wrapperKeys.firstNotNullOfOrNull { key ->
                when (val v = root[key]) {
                    is JsonArray -> v
                    is JsonObject -> JsonArray(v.values.filterIsInstance<JsonObject>())
                    else -> null
                }
            }
            wrapped ?: run {
                val objectValues = root.values.filterIsInstance<JsonObject>()
                // Keyed-by-id map vs single item object.
                if (objectValues.isNotEmpty() &&
                    root.str("name").isBlank() && root.str("category_name").isBlank()
                ) JsonArray(objectValues) else JsonArray(listOf(root))
            }
        }
        else -> JsonArray(emptyList())
    }

    /** One retry for transient network/5xx failures on huge endpoints. */
    private suspend fun <T> withRetry(block: suspend () -> T): T {
        var lastError: Throwable? = null
        repeat(2) { attempt ->
            try {
                return block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                lastError = e
                val retryable = e is IOException ||
                    (e is ApiException && e.message?.contains("HTTP 5") == true)
                if (!retryable || attempt == 1) throw e
                delay(1_500)
            }
        }
        throw lastError ?: ApiException("Request failed")
    }

    private fun apiUrl(profile: Profile, password: String, action: String?, extra: Map<String, String> = emptyMap()): String {
        val base = normalizeServer(profile.server)
        val sb = StringBuilder("$base/player_api.php?username=${enc(profile.username)}&password=${enc(password)}")
        if (action != null) sb.append("&action=").append(action)
        for ((k, v) in extra) sb.append("&").append(k).append("=").append(enc(v))
        return sb.toString()
    }

    private suspend fun apiJson(
        profile: Profile,
        password: String,
        action: String?,
        extra: Map<String, String> = emptyMap(),
        label: String = "Server",
    ): kotlinx.serialization.json.JsonElement {
        val text = getText(apiUrl(profile, password, action, extra), label)
        return withContext(Dispatchers.Default) { JsonUtil.parseOrNull(text) }
            ?: throw ApiException(
                "$label: server did not return valid data " +
                    "(starts with ${firstCharClass(text)}). Check the server address."
            )
    }

    /** Authenticate and return account info. Throws ApiException with a readable message. */
    suspend fun authenticate(profile: Profile, password: String): AccountInfo {
        val root = apiJson(profile, password, null, label = "Login").obj()
            ?: throw ApiException("Login: unexpected response from server")
        val userInfo = root["user_info"].obj()
            ?: root["userInfo"].obj()
            ?: throw ApiException("Login failed — check username and password")
        // auth arrives as 1 / "1" / true; some panels omit it entirely.
        val authRaw = userInfo.str("auth").lowercase()
        if (authRaw in setOf("0", "0.0", "false", "no")) {
            throw ApiException("Login failed — check username and password")
        }
        when (userInfo.str("status").lowercase()) {
            "expired" -> throw ApiException("This account has expired")
            "banned", "disabled" -> throw ApiException("This account is disabled by the provider")
        }
        return AccountInfo(
            status = userInfo.str("status"),
            expDate = parseEpochLoose(userInfo.str("exp_date")),
            maxConnections = userInfo.int("max_connections"),
            activeConnections = userInfo.int("active_cons"),
            isTrial = userInfo.bool("is_trial"),
            createdAt = parseEpochLoose(userInfo.str("created_at")),
        )
    }

    /** Epoch seconds from int/string/ms/date-string/null, never throws. */
    internal fun parseEpochLoose(raw: String): Long {
        val s = raw.trim()
        if (s.isBlank() || s.equals("null", true)) return 0L
        s.toLongOrNull()?.let { return if (it > 10_000_000_000L) it / 1000 else it }
        s.toDoubleOrNull()?.let {
            val v = it.toLong()
            return if (v > 10_000_000_000L) v / 1000 else v
        }
        for (f in listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd", "dd-MM-yyyy")) {
            try {
                val sdf = SimpleDateFormat(f, Locale.US)
                sdf.timeZone = TimeZone.getTimeZone("UTC")
                return (sdf.parse(s)?.time ?: 0L) / 1000
            } catch (e: Exception) {
                // try next format
            }
        }
        return 0L
    }

    /** All backdrop candidates from info/list object (array or string). */
    internal fun backdropCandidates(o: JsonObject?): List<String> {
        if (o == null) return emptyList()
        val out = ArrayList<String>()
        for (key in listOf("backdrop_path", "backdrop", "fanart", "background")) {
            val el = o[key] ?: continue
            when (el) {
                is JsonArray -> el.forEach { child ->
                    val v = JsonUtil.elementStr(child)
                    if (v.isNotBlank()) out.add(normalizeBackdropUrl(v))
                }
                else -> {
                    val v = JsonUtil.elementStr(el)
                    if (v.isNotBlank()) out.add(normalizeBackdropUrl(v))
                }
            }
        }
        return out.filter { it.isNotBlank() }
    }

    internal fun normalizeBackdropUrl(raw: String): String {
        val url = raw.trim()
        return when {
            url.isBlank() || url.equals("null", ignoreCase = true) -> ""
            url.startsWith("http://", true) || url.startsWith("https://", true) -> url
            url.startsWith("//") -> "https:$url"
            url.startsWith("/") -> "https://image.tmdb.org/t/p/w1280$url"
            else -> ""
        }
    }

    internal fun parseCategories(arr: JsonArray, type: ContentType): List<Category> =
        arr.mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            val id = o.firstStr("category_id", "id")
            val name = o.str("category_name")
            if (id.isBlank() || name.isBlank()) null else Category(id, name, type)
        }

    internal fun parseStreams(arr: JsonArray, type: ContentType): List<StreamItem> =
        arr.mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            val id = when (type) {
                ContentType.SERIES -> o.firstStr("series_id", "stream_id", "id")
                else -> o.firstStr("stream_id", "id")
            }
            val name = o.str("name")
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            StreamItem(
                id = id,
                name = name,
                icon = o.firstStr("stream_icon", "cover", "movie_image"),
                categoryId = o.str("category_id").ifBlank {
                    o["category_ids"].arr().firstOrNull()
                        ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                        .orEmpty()
                },
                type = type,
                ext = o.str("container_extension"),
                rating = CatalogQuery.normalizeRating(o.double("rating")),
                added = o.long("added"),
                // Catalog list items stay lean (see CatalogStreamParser):
                // plot/castMembers are fetched per title on detail screens.
                plot = "",
                cast = CatalogQuery.parseCastNames(
                    o.str("cast").ifBlank {
                        parseCast(o).joinToString(", ") { it.name }
                    }
                ).take(8).joinToString(", "),
                castMembers = emptyList(),
                director = CatalogQuery.parseCastNames(
                    parseDirectorNames(o).joinToString(", ")
                        .ifBlank { o.str("director") }
                ).take(4).joinToString(", "),
                backdrop = CatalogQuery.chooseBackdrop(
                    backdropCandidates(o),
                    o.firstStr("stream_icon", "cover", "movie_image"),
                ),
                genre = o.str("genre"),
                releaseDate = o.firstStr("releaseDate", "release_date"),
                trailer = o.str("youtube_trailer"),
                tvArchive = o.bool("tv_archive"),
                archiveDurationDays = o.int("tv_archive_duration"),
                epgChannelId = o.str("epg_channel_id"),
            )
        }.distinctBy { it.id }

    /**
     * Streaming parse first; on failure (or empty result from a non-empty
     * body) retry the section once with the legacy tolerant parser.
     */
    private suspend fun <T> fetchWithLegacyFallback(
        label: String,
        url: String,
        onBytes: (received: Long, total: Long) -> Unit = { _, _ -> },
        onCompleteBytes: (Long) -> Unit = {},
        streamParse: (InputStream) -> T,
        legacyParse: (JsonElement) -> T,
        isEmpty: (T) -> Boolean,
    ): T {
        var received = 0L
        val streamingError: Throwable = try {
            val result = withRetry {
                getParsed(url, label, onBytes = { r, t ->
                    received = r
                    onBytes(r, t)
                }) { input -> streamParse(input) }
            }
            if (!isEmpty(result) || received <= 128) {
                onCompleteBytes(received)
                return result
            }
            ApiException("$label: streaming parser found no items in $received bytes")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            e
        }
        return try {
            var legacyReceived = 0L
            val result = getLegacyParsed(url, label, onBytes = { r, t ->
                legacyReceived = r
                onBytes(r, t)
            }, parser = legacyParse)
            onCompleteBytes(legacyReceived)
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw ApiException(
                "${streamingError.message ?: "$label: load failed"} " +
                    "(fallback also failed: ${e.message ?: "unknown error"})"
            )
        }
    }

    /**
     * Fetch the whole catalog concurrently — Live TV, Movies and Series
     * plus all three category lists in parallel (v1.2.60; was six
     * sequential requests, so total time was their sum) — streaming
     * each section straight from the network (see
     * [CatalogStreamParser]) and reporting progress via [onProgress]
     * (step, count), [onBytes] (step, received, total) and [onWarning]
     * for sections that fell back to [previous] data.
     *
     * Per-section resilience: if a section fails after retry and a
     * previous catalog has that section, the previous data is kept and a
     * warning is reported instead of losing the whole catalog or crashing.
     */
    suspend fun fetchCatalog(
        profile: Profile,
        password: String,
        previous: Catalog? = null,
        onProgress: (step: String, count: Int) -> Unit = { _, _ -> },
        onBytes: (step: String, received: Long, total: Long) -> Unit = { _, _, _ -> },
        onSectionBytes: (step: String, bytes: Long) -> Unit = { _, _ -> },
        onWarning: (message: String) -> Unit = {},
    ): Catalog {
        val account = authenticate(profile, password)
        onProgress("account", 0)

        suspend fun categories(
            action: String,
            type: ContentType,
            fallback: List<Category>?,
        ): List<Category> = try {
            fetchWithLegacyFallback(
                label = "${type.name.lowercase().replaceFirstChar { it.uppercase() }} categories",
                url = apiUrl(profile, password, action),
                streamParse = { input -> CatalogStreamParser.parseCategories(input, type) },
                legacyParse = { root -> parseCategories(legacyArray(root), type) },
                isEmpty = { it.isEmpty() },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (fallback != null) fallback else throw e
        }

        suspend fun section(
            step: String,
            label: String,
            action: String,
            type: ContentType,
            fallback: List<StreamItem>?,
        ): List<StreamItem> = try {
            val items = fetchWithLegacyFallback(
                label = label,
                url = apiUrl(profile, password, action),
                onBytes = { received, total -> onBytes(step, received, total) },
                onCompleteBytes = { bytes -> onSectionBytes(step, bytes) },
                streamParse = { input -> CatalogStreamParser.parseStreams(input, type) },
                legacyParse = { root -> parseStreams(legacyArray(root), type) },
                isEmpty = { it.isEmpty() },
            )
            onProgress(step, items.size)
            items
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (fallback != null) {
                onWarning(
                    "$label could not refresh (${e.message ?: "network error"}) — " +
                        "kept your previous $label."
                )
                onProgress(step, fallback.size)
                fallback
            } else {
                throw e
            }
        }

        // All six requests at once on the shared connection pool; each
        // section still stream-parses (no whole-body String/tree), and
        // per-section fallback above keeps a failed section from
        // cancelling the rest when previous data exists.
        lateinit var liveCats: List<Category>
        lateinit var live: List<StreamItem>
        lateinit var vodCats: List<Category>
        lateinit var vod: List<StreamItem>
        lateinit var seriesCats: List<Category>
        lateinit var series: List<StreamItem>
        coroutineScope {
            val liveCatsD = async {
                categories("get_live_categories", ContentType.LIVE, previous?.liveCategories)
            }
            val liveD = async {
                section("live", "Live TV", "get_live_streams", ContentType.LIVE, previous?.live)
            }
            val vodCatsD = async {
                categories("get_vod_categories", ContentType.VOD, previous?.vodCategories)
            }
            val vodD = async {
                section("vod", "Movies", "get_vod_streams", ContentType.VOD, previous?.vod)
            }
            val seriesCatsD = async {
                categories("get_series_categories", ContentType.SERIES, previous?.seriesCategories)
            }
            val seriesD = async {
                section("series", "Series", "get_series", ContentType.SERIES, previous?.series)
            }
            liveCats = liveCatsD.await()
            live = liveD.await()
            vodCats = vodCatsD.await()
            vod = vodD.await()
            seriesCats = seriesCatsD.await()
            series = seriesD.await()
        }
        return Catalog(
            liveCategories = liveCats,
            vodCategories = vodCats,
            seriesCategories = seriesCats,
            live = live,
            vod = vod,
            series = series,
            account = account,
            fetchedAt = System.currentTimeMillis(),
        )
    }

    /** Enrich a movie with plot/cast/etc from get_vod_info. */
    suspend fun vodInfo(profile: Profile, password: String, item: StreamItem): StreamItem {
        val root = apiJson(profile, password, "get_vod_info", mapOf("vod_id" to item.id)).obj()
            ?: return item
        val info = root["info"].obj() ?: return item
        val members = parseCast(info)
        return item.copy(
            plot = info.str("plot").ifBlank { item.plot },
            cast = members.joinToString(", ") { it.name }
                .ifBlank { info.str("cast") }.ifBlank { item.cast },
            castMembers = members.ifEmpty { item.castMembers },
            director = parseDirectorNames(info).joinToString(", ")
                .ifBlank { info.str("director") }.ifBlank { item.director },
            genre = info.str("genre").ifBlank { item.genre },
            releaseDate = info.firstStr("releasedate", "release_date").ifBlank { item.releaseDate },
            rating = CatalogQuery.normalizeRating(info.double("rating")).takeIf { it > 0 } ?: CatalogQuery.normalizeRating(item.rating),
            durationSecs = info.long("duration_secs"),
            trailer = info.str("youtube_trailer").ifBlank { item.trailer },
            icon = info.firstStr("movie_image", "cover_big").ifBlank { item.icon },
            backdrop = CatalogQuery.chooseBackdrop(
                backdropCandidates(info) + listOf(item.backdrop),
                info.firstStr("movie_image", "cover_big").ifBlank { item.icon },
            ),
        )
    }

    suspend fun seriesInfo(profile: Profile, password: String, item: StreamItem): SeriesDetail {
        val root = apiJson(profile, password, "get_series_info", mapOf("series_id" to item.id)).obj()
            ?: throw ApiException("Could not load series info")
        val info = root["info"].obj()
        val seriesMembers = if (info != null) parseCast(info) else emptyList()
        val enriched = if (info != null) item.copy(
            plot = info.str("plot").ifBlank { item.plot },
            cast = seriesMembers.joinToString(", ") { it.name }
                .ifBlank { info.str("cast") }.ifBlank { item.cast },
            castMembers = seriesMembers.ifEmpty { item.castMembers },
            director = parseDirectorNames(info).joinToString(", ")
                .ifBlank { info.str("director") }.ifBlank { item.director },
            genre = info.str("genre").ifBlank { item.genre },
            releaseDate = info.firstStr("releaseDate", "release_date").ifBlank { item.releaseDate },
            rating = CatalogQuery.normalizeRating(info.double("rating")).takeIf { it > 0 } ?: CatalogQuery.normalizeRating(item.rating),
            trailer = info.str("youtube_trailer").ifBlank { item.trailer },
            icon = info.firstStr("cover", "cover_big").ifBlank { item.icon },
            backdrop = CatalogQuery.chooseBackdrop(
                backdropCandidates(info) + listOf(item.backdrop),
                info.firstStr("cover", "cover_big").ifBlank { item.icon },
            ),
        ) else item

        val episodes = mutableListOf<Episode>()
        val seasonsSet = sortedSetOf<Int>()
        val episodesObj = root["episodes"].obj()
        val episodeGroups: List<Pair<Int, JsonArray>> = when {
            episodesObj != null -> episodesObj.entries.mapNotNull { (seasonKey, seasonEl) ->
                val seasonNum = seasonKey.filter { it.isDigit() }.toIntOrNull()
                    ?: return@mapNotNull null
                seasonNum to seasonEl.arr()
            }
            root["episodes"] is JsonArray -> listOf(1 to root["episodes"].arr())
            else -> emptyList()
        }
        run {
            for ((seasonNum, seasonArr) in episodeGroups) {
                seasonsSet.add(seasonNum)
                for (epEl in seasonArr) {
                    val o = epEl.obj() ?: continue
                    if (o.str("id").isBlank()) continue
                    val epInfo = o["info"].obj()
                    episodes.add(
                        Episode(
                            id = o.str("id"),
                            title = o.str("title").ifBlank { "Episode ${o.int("episode_num")}" },
                            season = o.int("season").takeIf { it > 0 } ?: seasonNum,
                            episodeNum = o.int("episode_num"),
                            ext = o.str("container_extension").ifBlank { "mp4" },
                            plot = epInfo?.str("plot").orEmpty(),
                            durationSecs = epInfo?.long("duration_secs") ?: 0L,
                            icon = epInfo?.firstStr("movie_image", "cover_big").orEmpty(),
                            releaseDate = epInfo?.firstStr("releasedate", "release_date").orEmpty(),
                            rating = CatalogQuery.normalizeRating(epInfo?.double("rating") ?: 0.0),
                        )
                    )
                }
            }
        }
        // Some panels return seasons metadata without episode groupings.
        root["seasons"].arr().forEach { el ->
            el.obj()?.int("season_number")?.takeIf { it > 0 }?.let { seasonsSet.add(it) }
        }
        return SeriesDetail(
            item = enriched,
            seasons = seasonsSet.toList(),
            episodes = episodes.sortedWith(compareBy({ it.season }, { it.episodeNum })),
        )
    }


    // ---- Cast / director parsing (every shape Xtream panels return) ----

    private fun normalizePhotoUrl(raw: String): String {
        val url = raw.trim()
        return when {
            url.isBlank() || url.equals("null", ignoreCase = true) -> ""
            url.startsWith("http://", true) || url.startsWith("https://", true) -> url
            url.startsWith("//") -> "https:$url"
            // TMDB profile paths arrive as "/abc123.jpg".
            url.startsWith("/") -> "https://image.tmdb.org/t/p/w185$url"
            else -> ""
        }
    }

    private fun memberFromString(raw: String): CastMember? {
        var text = raw.trim().trim('"', '\'')
        if (text.isBlank() || text.equals("null", ignoreCase = true)) return null
        var character = ""
        val asIdx = text.indexOf(" as ", ignoreCase = true)
        if (asIdx > 0) {
            character = text.substring(asIdx + 4).trim()
            text = text.substring(0, asIdx).trim()
        } else if (text.endsWith(")") && text.contains("(")) {
            character = text.substringAfterLast("(").removeSuffix(")").trim()
            text = text.substringBeforeLast("(").trim()
        }
        if (text.isBlank()) return null
        return CastMember(name = text, character = character)
    }

    private fun memberFromObject(o: JsonObject): CastMember? {
        val name = o.firstStr(
            "name", "actor", "actor_name", "original_name", "person", "cast_name",
        )
        if (name.isBlank()) return null
        return CastMember(
            name = name,
            character = o.firstStr("character", "role", "character_name"),
            photoUrl = normalizePhotoUrl(
                o.firstStr(
                    "profile_path", "profilePath", "image", "photo", "picture",
                    "avatar", "profile_image", "img", "url", "photo_url",
                )
            ),
        )
    }

    private fun membersFromElement(element: JsonElement?): List<CastMember> =
        when (element) {
            null -> emptyList()
            is JsonPrimitive -> {
                val text = element.content.trim()
                when {
                    text.isBlank() -> emptyList()
                    // JSON-encoded array/object stuffed into a string field.
                    text.startsWith("[") || text.startsWith("{") ->
                        membersFromElement(JsonUtil.parseOrNull(text))
                    else -> CatalogQuery.parseCastNames(text)
                        .mapNotNull { memberFromString(it) }
                }
            }
            is JsonArray -> element.flatMap { membersFromElement(it) }
            is JsonObject -> {
                val nested = element["cast"] ?: element["actors"]
                if (nested != null) membersFromElement(nested)
                else listOfNotNull(memberFromObject(element))
            }
            else -> emptyList()
        }

    /**
     * Cast with photos/characters from an info object. Handles comma
     * strings, arrays of strings, arrays of objects, credits.cast,
     * tmdb sub-objects, and separate cast_images photo lists/maps.
     */
    internal fun parseCast(info: JsonObject?): List<CastMember> {
        if (info == null) return emptyList()
        var members = emptyList<CastMember>()
        val sources = listOf(info, info["tmdb"].obj(), info["credits"].obj())
        for (source in sources) {
            if (source == null) continue
            for (key in listOf("cast", "actors", "cast_members", "tmdb_cast")) {
                val found = membersFromElement(source[key])
                if (found.isNotEmpty()) {
                    members = CatalogQuery.mergeCastMembers(members, found)
                }
            }
        }
        // Separate photo collections: aligned URL arrays, object arrays,
        // or a name -> url map.
        val photoByKey = mutableMapOf<String, String>()
        val alignedPhotos = mutableListOf<String>()
        for (source in sources) {
            if (source == null) continue
            for (key in listOf("cast_images", "actor_images", "profile_images")) {
                when (val el = source[key]) {
                    is JsonArray -> el.forEach { entry ->
                        when (entry) {
                            is JsonPrimitive ->
                                alignedPhotos.add(normalizePhotoUrl(entry.content))
                            is JsonObject -> memberFromObject(entry)?.let { m ->
                                if (m.photoUrl.isNotBlank()) {
                                    photoByKey[CatalogQuery.personKey(m.name)] = m.photoUrl
                                }
                            }
                            else -> Unit
                        }
                    }
                    is JsonObject -> el.entries.forEach { (name, value) ->
                        val url = (value as? JsonPrimitive)?.content.orEmpty()
                        val normalized = normalizePhotoUrl(url)
                        if (normalized.isNotBlank()) {
                            photoByKey[CatalogQuery.personKey(name)] = normalized
                        }
                    }
                    else -> Unit
                }
            }
        }
        if (members.isEmpty() && photoByKey.isNotEmpty()) {
            members = photoByKey.entries.map { (key, url) ->
                CastMember(name = key.replaceFirstChar { it.uppercase() }, photoUrl = url)
            }
        }
        return members.mapIndexed { index, member ->
            if (member.photoUrl.isNotBlank()) member
            else member.copy(
                photoUrl = photoByKey[CatalogQuery.personKey(member.name)]
                    ?: alignedPhotos.getOrNull(index).orEmpty()
            )
        }
    }

    internal fun parseDirectorNames(info: JsonObject?): List<String> {
        if (info == null) return emptyList()
        val sources = listOf(info, info["tmdb"].obj())
        for (source in sources) {
            if (source == null) continue
            for (key in listOf("director", "directors")) {
                val names = membersFromElement(source[key]).map { it.name }
                if (names.isNotEmpty()) return names
            }
        }
        return emptyList()
    }

    internal fun decodeEpgText(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        // Only attempt base64 when the whole string looks like base64; plain
        // titles (with spaces/punctuation) pass through untouched.
        val looksBase64 = trimmed.length >= 8 && trimmed.length % 4 == 0 &&
            trimmed.all { it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' }
        if (!looksBase64) return trimmed
        return try {
            val bytes = java.util.Base64.getDecoder().decode(trimmed)
            // Strict UTF-8: plain words that happen to be valid base64 usually
            // decode to invalid UTF-8 and are rejected here.
            val decoded = Charsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(bytes)).toString()
            val printable = decoded.count { !it.isISOControl() }
            if (decoded.isBlank() || printable < decoded.length * 0.95) trimmed
            else decoded.trim()
        } catch (e: Exception) {
            trimmed
        }
    }

    internal fun parseEpg(listings: JsonArray): List<EpgProgram> =
        listings.mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            var start = o.long("start_timestamp").takeIf { it > 0 }
                ?: parseEpgDate(o.str("start"))
            var end = o.long("stop_timestamp").takeIf { it > 0 }
                ?: parseEpgDate(o.str("end"))
            if (start > 10_000_000_000L) start /= 1000 // milliseconds, not seconds
            if (end > 10_000_000_000L) end /= 1000
            if (end <= start) return@mapNotNull null
            EpgProgram(
                title = decodeEpgText(o.str("title")).ifBlank { "No information" },
                description = decodeEpgText(o.str("description")),
                start = start,
                end = end,
            )
        }.sortedBy { it.start }

    private fun parseEpgDate(raw: String): Long {
        if (raw.isBlank()) return 0L
        val formats = listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm")
        for (f in formats) {
            try {
                val sdf = SimpleDateFormat(f, Locale.US)
                return (sdf.parse(raw)?.time ?: 0L) / 1000
            } catch (e: Exception) {
                // try next
            }
        }
        return 0L
    }

    /** Short EPG (now/next) for a live channel. */
    suspend fun shortEpg(profile: Profile, password: String, streamId: String, limit: Int = 4): List<EpgProgram> {
        val root = apiJson(
            profile, password, "get_short_epg",
            mapOf("stream_id" to streamId, "limit" to limit.toString())
        ).obj() ?: return emptyList()
        return parseEpg(root["epg_listings"].arr())
    }

    /** Full EPG table for a live channel. */
    suspend fun fullEpg(profile: Profile, password: String, streamId: String): List<EpgProgram> {
        val root = apiJson(
            profile, password, "get_simple_data_table",
            mapOf("stream_id" to streamId)
        ).obj() ?: return emptyList()
        return parseEpg(root["epg_listings"].arr())
    }

    // ---- M3U ----

    suspend fun fetchM3u(
        url: String,
        onBytes: (received: Long, total: Long) -> Unit = { _, _ -> },
    ): Catalog = withRetry {
        getParsed(url, label = "Playlist", onBytes = onBytes) { input ->
            parseM3uLines(
                BufferedReader(InputStreamReader(input, Charsets.UTF_8), 64 * 1024)
                    .lineSequence()
            )
        }
    }

    fun parseM3u(text: String): Catalog = parseM3uLines(text.lineSequence())

    internal fun parseM3uLines(lines: Sequence<String>): Catalog {
        var sawExtinf = false
        val items = mutableListOf<StreamItem>()
        val categoryNames = linkedSetOf<String>()
        var pendingName = ""
        var pendingLogo = ""
        var pendingGroup = ""
        var pendingTvgId = ""
        for (rawLine in lines) {
            val line = rawLine.trim()
            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    sawExtinf = true
                    pendingName = extinfName(line)
                    pendingLogo = attr(line, "tvg-logo")
                    pendingGroup = attr(line, "group-title")
                    pendingTvgId = attr(line, "tvg-id")
                    if (pendingName.isBlank()) pendingName = attr(line, "tvg-name")
                }
                line.isNotEmpty() && !line.startsWith("#") &&
                    (line.startsWith("http://", true) || line.startsWith("https://", true) ||
                        line.startsWith("rtmp://", true) || line.startsWith("rtsp://", true)) -> {
                    val group = pendingGroup.ifBlank { "Playlist" }
                    categoryNames.add(group)
                    items.add(
                        StreamItem(
                            id = "m3u_" + Integer.toHexString(line.hashCode()),
                            name = pendingName.ifBlank { "Channel" },
                            icon = pendingLogo,
                            categoryId = group,
                            type = ContentType.LIVE,
                            directUrl = line,
                            epgChannelId = pendingTvgId,
                        )
                    )
                    pendingName = ""; pendingLogo = ""; pendingGroup = ""; pendingTvgId = ""
                }
            }
        }
        if (!sawExtinf) throw ApiException("That URL did not return an M3U playlist")
        if (items.isEmpty()) throw ApiException("No channels found in that playlist")
        return Catalog(
            liveCategories = categoryNames.map { Category(it, it, ContentType.LIVE) },
            live = items,
            fetchedAt = System.currentTimeMillis(),
        )
    }

    private val attrRegexes = mutableMapOf<String, Regex>()

    private fun attr(line: String, name: String): String {
        val regex = attrRegexes.getOrPut(name) {
            Regex("""$name="([^"]*)"""", RegexOption.IGNORE_CASE)
        }
        return regex.find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }

    /** EXTINF display name: text after the first comma outside quotes. */
    private fun extinfName(line: String): String {
        var inQuotes = false
        for (i in line.indices) {
            when (line[i]) {
                '"' -> inQuotes = !inQuotes
                ',' -> if (!inQuotes) return line.substring(i + 1).trim()
            }
        }
        return ""
    }
}

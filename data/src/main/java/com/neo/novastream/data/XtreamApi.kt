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
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Job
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

open class ApiException(
    message: String,
    /** HTTP status when the failure came from a response. */
    val httpCode: Int = 0,
    /** Retry-After horizon in ms (Audit2 #13), 0 when absent. */
    val retryAfterMs: Long = 0L,
) : Exception(message)

data class AuthTestOutcome(
    val account: AccountInfo,
    val viaBackup: Boolean,
    val primaryErrorMessage: String? = null,
)

/** Cleartext-login risk level (see XtreamApi.cleartextLoginRisk). */
enum class CleartextLoginRisk { NONE, LOCAL_NETWORK, PUBLIC }

/**
 * Xtream Codes player_api.php client + M3U playlist parser.
 * Credentials are only ever sent to the server the user entered, and are never logged.
 */
class XtreamApi(private val userAgent: String) {

    private val client = OkHttpClient.Builder()
        // Sequential catalog sections reuse one warm connection from
        // this pool instead of reconnecting per request (v1.2.60).
        // Catalog downloads set Accept-Encoding: gzip in
        // getParsed so wire-byte progress is exact (v1.2.384);
        // small endpoints keep OkHttp transparent gzip.
        .dispatcher(Dispatcher().apply {
            maxRequests = 16
            maxRequestsPerHost = 8
        })
        .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
        .protocols(listOf(okhttp3.Protocol.HTTP_2, okhttp3.Protocol.HTTP_1_1))
        .retryOnConnectionFailure(true)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        // Audit2 #10: manual credential-aware redirects (no
        // https downgrade, no cross-host query-credential bounce,
        // same-host http->https upgrade allowed).
        .followRedirects(false)
        .addInterceptor(CredentialRedirect.interceptor())
        .callTimeout(600, TimeUnit.SECONDS)
        .build()

    companion object {
    fun parseDurationSecs(raw: String): Long {
        val text = raw.trim()
        if (text.isBlank()) return 0L
        val parts = text.split(":").mapNotNull {
            it.trim().toLongOrNull()
        }
        if (parts.size == 3) {
            return parts[0] * 3600 + parts[1] * 60 + parts[2]
        }
        if (parts.size == 2) return parts[0] * 60 + parts[1]
        val mins = Regex("(\\d+)").find(text)?.value
            ?.toLongOrNull() ?: return 0L
        return if (text.contains("h", true)) {
            val h = Regex("(\\d+)\\s*h").find(text)?.value
                ?.filter { it.isDigit() }?.toLongOrNull() ?: 0L
            val m = Regex("(\\d+)\\s*m").find(text)?.value
                ?.filter { it.isDigit() }?.toLongOrNull() ?: 0L
            h * 3600 + m * 60
        } else mins * 60
    }

        // Small endpoints (auth/EPG/detail) stay tightly capped; catalog
        // sections stream and get a much larger ceiling.
        private const val MAX_BODY_BYTES = 16L * 1024 * 1024
        private const val MAX_CATALOG_BYTES = 256L * 1024 * 1024
        private const val MAX_LEGACY_BYTES = 128L * 1024 * 1024

        /**
         * Precompiled M3U attribute regexes for every attribute
         * name the parser looks up, shared process-wide. The map
         * is immutable and Regex is thread-safe, so parallel
         * playlist parses on one XtreamApi (or several) can read
         * it concurrently — the previous per-instance
         * mutableMap + getOrPut raced under concurrent parses
         * and recompiled the same patterns per instance.
         */
        private val ATTR_REGEXES: Map<String, Regex> = listOf(
            "x-tvg-url", "url-tvg", "tvg-url",
            "tvg-logo", "group-title", "tvg-id", "tvg-name",
            "catchup-type", "catchup", "archive-type",
            "catchup-source", "archive-source",
            "catchup-days", "catchup_days", "tvg-rec",
            "catchup-correction",
        ).associateWith { name -> attrRegex(name) }

        private fun attrRegex(name: String): Regex = Regex(
            """$name\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s,]+))""",
            RegexOption.IGNORE_CASE,
        )

        /** Normalize a user-entered server into scheme://host[:port] with no trailing slash. */
        fun normalizeServer(raw: String): String {
            var s = raw.trim().trimEnd('/')
            if (s.isEmpty()) return ""
            if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) {
                s = "http://$s"
            }
            // Audit2 #14: preserve a reverse-proxy base path
            // (host/xtream/...); strip only known panel suffixes
            // the user may have pasted.
            val url = s.toHttpUrlOrNull() ?: return s
            val portPart = if ((url.scheme == "http" && url.port != 80) ||
                (url.scheme == "https" && url.port != 443)
            ) ":${url.port}" else ""
            val host = if (url.host.contains(':')) "[${url.host}]" else url.host
            var path = url.encodedPath.trimEnd('/')
            for (suffix in listOf(
                "/player_api.php", "/get.php", "/c", "/portal.php",
            )) {
                if (path.endsWith(suffix, ignoreCase = true)) {
                    path = path.dropLast(suffix.length).trimEnd('/')
                    break
                }
            }
            return "${url.scheme}://$host$portPart$path"
        }

        /**
         * Cleartext-login risk of a user-entered server (audit F).
         * Xtream credentials ride in the request URL, so any http
         * server exposes them on the path. The old UI check only
         * matched an explicit "http://" prefix, but a scheme-less
         * "host:8080" normalizes to http too and warned about
         * nothing. LOCAL_NETWORK (loopback/private/.local) still
         * warns, with softer wording available to the UI.
         */
        fun cleartextLoginRisk(rawServer: String): CleartextLoginRisk {
            val normalized = normalizeServer(rawServer)
            if (normalized.isBlank()) return CleartextLoginRisk.NONE
            val url = normalized.toHttpUrlOrNull()
                ?: return CleartextLoginRisk.NONE
            if (url.scheme != "http") return CleartextLoginRisk.NONE
            val host = url.host.lowercase()
            val local = host == "localhost" || host.endsWith(".local") ||
                host == "::1" || host.startsWith("127.") ||
                host.startsWith("10.") || host.startsWith("192.168.") ||
                Regex("""172\.(1[6-9]|2\d|3[01])\..*""").matches(host) ||
                host.startsWith("169.254.") ||
                (host.startsWith("fc") && ':' in host) ||
                (host.startsWith("fd") && ':' in host) ||
                host.startsWith("fe80:")
            return if (local) {
                CleartextLoginRisk.LOCAL_NETWORK
            } else {
                CleartextLoginRisk.PUBLIC
            }
        }

        /** True when the login form must show the unencrypted-
         *  credentials warning for [rawServer] (primary or backup). */
        fun needsCleartextLoginWarning(rawServer: String): Boolean =
            cleartextLoginRisk(rawServer) != CleartextLoginRisk.NONE

        /**
         * First-load incremental publish (audit F): a partial
         * catalog holding the sections fetched so far, so Live can
         * paint while Movies/Series still download instead of the
         * loading screen holding until the slowest section lands.
         * Unfetched sections stay empty and [Catalog.fetchedAt]
         * stays 0 — a partial must never be cached or treated as
         * fresh. Only for a genuine first load (no usable previous
         * catalog); a refresh keeps showing the whole old catalog
         * until the whole new one is ready.
         */
        fun shouldPublishPartial(previous: Catalog?): Boolean =
            previous == null ||
                (previous.live.isEmpty() && previous.vod.isEmpty() &&
                    previous.series.isEmpty())

        fun partialCatalog(
            account: AccountInfo?,
            liveCategories: List<Category> = emptyList(),
            live: List<StreamItem> = emptyList(),
            vodCategories: List<Category> = emptyList(),
            vod: List<StreamItem> = emptyList(),
            seriesCategories: List<Category> = emptyList(),
            series: List<StreamItem> = emptyList(),
        ): Catalog = Catalog(
            liveCategories = liveCategories,
            vodCategories = vodCategories,
            seriesCategories = seriesCategories,
            live = live,
            vod = CanonicalId.enrich(vod),
            series = CanonicalId.enrich(series),
            account = account,
            fetchedAt = 0L,
        )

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

        /**
         * The profile pointed at its backup server, or null when no
         * distinct backup is configured. Same credentials — a backup
         * server is the same account on another host.
         */
        fun backupProfile(profile: Profile): Profile? {
            if (profile.type != ProfileType.XTREAM) return null
            val backup = normalizeServer(profile.backupServer)
            if (backup.isBlank() ||
                backup.equals(normalizeServer(profile.server), true)
            ) {
                return null
            }
            return profile.copy(server = backup, backupServer = profile.server)
        }

        /**
         * Profile whose server playback/detail URLs should use
         * first: normally the primary; when the loaded catalog came
         * from the backup server its stream ids belong there, so
         * the backup becomes primary and the original primary is
         * the fallback (see [fallbackProfile]).
         */
        fun effectiveProfile(profile: Profile, catalogViaBackup: Boolean): Profile =
            if (catalogViaBackup) backupProfile(profile) ?: profile else profile

        /** The other server, for one-shot playback failover. */
        fun fallbackProfile(profile: Profile, catalogViaBackup: Boolean): Profile? =
            backupProfile(effectiveProfile(profile, catalogViaBackup))

        private fun enc(s: String): String =
            URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    }

    private data class TextResponse(
        val text: String,
        val httpCode: Int,
        val contentType: String?,
        val finalHost: String,
        val redirectCount: Int,
        val serverHeader: String?,
        val cloudflareRayPresent: Boolean,
    )

    /** Retry-After seconds (or HTTP-date) -> ms, bounded. */
    private fun retryAfterMs(response: okhttp3.Response): Long {
        val raw = response.header("Retry-After")?.trim() ?: return 0L
        raw.toLongOrNull()?.let {
            return (it * 1000L).coerceIn(0L, 120_000L)
        }
        return runCatching {
            val date = java.text.SimpleDateFormat(
                "EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US,
            ).parse(raw)?.time ?: return 0L
            (date - System.currentTimeMillis())
                .coerceIn(0L, 120_000L)
        }.getOrDefault(0L)
    }

    private fun redirectCount(response: okhttp3.Response): Int {
        // Manual redirect interceptor: count rides a header.
        response.header(CredentialRedirect.REDIRECT_COUNT_HEADER)
            ?.toIntOrNull()?.let { return it }
        var count = 0
        var prior = response.priorResponse
        while (prior != null) {
            count++
            prior = prior.priorResponse
        }
        return count
    }

    private suspend fun getTextWithMeta(
        url: String,
        label: String = "Server",
        secrets: Collection<String> = emptyList(),
    ): TextResponse =
        withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "application/json, text/plain, */*")
            .build()
        val call = client.newCall(request)
        // Cancellation actually cancels the socket (v1.2.136):
        // abandoned hedged/dwell requests used to hold panel
        // connections + IO threads until the 180s read timeout,
        // starving the title actually opened.
        val cancelHandle = currentCoroutineContext()[Job]
            ?.invokeOnCompletion { cause ->
                if (cause is CancellationException) call.cancel()
            }
        try {
        call.execute().use { response ->
            val body = response.body
            if (!response.isSuccessful) {
                // Read only a bounded snippet so an HTML block/challenge
                // page can be classified safely. Never retain the URL,
                // path, query, username or password in diagnostics.
                val snippet = if (body == null) "" else runCatching {
                    maybeDecompress(body.byteStream(), response.header("Content-Encoding"))
                        .use { input ->
                            val bytes = ByteArray(65_536)
                            var total = 0
                            while (total < bytes.size) {
                                val read = input.read(bytes, total, bytes.size - total)
                                if (read < 0) break
                                total += read
                            }
                            String(bytes, 0, total, Charsets.UTF_8)
                        }
                }.getOrDefault("")
                if (LoginDiagnostics.isHtml(response.header("Content-Type"), snippet)) {
                    val diagnostic = LoginDiagnostics.fromResponse(
                        httpCode = response.code,
                        contentType = response.header("Content-Type"),
                        finalHost = response.request.url.host,
                        redirectCount = redirectCount(response),
                        serverHeader = response.header("Server"),
                        cloudflareRayPresent = response.header("CF-Ray") != null,
                        body = snippet,
                        firstCharClass = firstCharClass(snippet),
                        secrets = secrets,
                    )
                    throw LoginHtmlException(
                        "$label: server returned an HTML page instead of Xtream data. " +
                            diagnostic.summary(),
                        diagnostic,
                    )
                }
                throw ApiException(
                    "$label: server returned HTTP ${response.code} " +
                        "(content-type ${response.header("Content-Type") ?: "unknown"})",
                    httpCode = response.code,
                    retryAfterMs = retryAfterMs(response),
                )
            }
            if (body == null) {
                return@use TextResponse(
                    text = "",
                    httpCode = response.code,
                    contentType = response.header("Content-Type"),
                    finalHost = response.request.url.host,
                    redirectCount = redirectCount(response),
                    serverHeader = response.header("Server"),
                    cloudflareRayPresent = response.header("CF-Ray") != null,
                )
            }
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
            TextResponse(
                text = out.toString(Charsets.UTF_8.name()),
                httpCode = response.code,
                contentType = response.header("Content-Type"),
                finalHost = response.request.url.host,
                redirectCount = redirectCount(response),
                serverHeader = response.header("Server"),
                cloudflareRayPresent = response.header("CF-Ray") != null,
            )
        }
        } finally {
            cancelHandle?.dispose()
        }
    }

    /**
     * Detect gzip/deflate magic for explicit-gzip catalog
     * downloads (getParsed, v1.2.384 wire-byte progress),
     * double-compressed, or mislabelled responses. Small
     * endpoints do not set Accept-Encoding, so OkHttp
     * transparently gunzips those before they reach here.
     */
    fun maybeDecompress(input: InputStream, contentEncoding: String?): InputStream {
        val pushback = PushbackInputStream(input, 2)
        val b1 = pushback.read()
        val b2 = pushback.read()
        if (b2 != -1) pushback.unread(b2)
        if (b1 != -1) pushback.unread(b1)
        return when {
            b1 == 0x1F && b2 == 0x8B -> GZIPInputStream(pushback, 256 * 1024)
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
            // Throttle progress callbacks: every ~256 KB
            // keeps the bar smooth (the fill tweens between
            // exact numbers) without recomposing the loading
            // screen / republishing state per network chunk
            // while the parser is trying to keep up.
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
        onDecompressed: (Long) -> Unit = {},
        maxBytes: Long = MAX_CATALOG_BYTES,
        parser: (InputStream) -> T,
    ): T = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "application/json, text/plain, */*")
            // Explicit gzip (v1.2.384): OkHttp transparent gzip
            // strips Content-Length, and the old counter ran
            // after decompression, so percent divided
            // decompressed bytes by compressed length or a
            // guess. With the header set by us, Content-Length
            // stays and we count WIRE bytes before
            // maybeDecompress: received/total are the same
            // compressed body, so percent is exact.
            .header("Accept-Encoding", "gzip")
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
                            "(content-type ${response.header("Content-Type") ?: "unknown"})",
                        httpCode = response.code,
                        retryAfterMs = retryAfterMs(response),
                    )
                }
                val body = response.body
                    ?: throw ApiException("$label: empty response from server")
                val total = body.contentLength()
                if (total > maxBytes) {
                    throw ApiException("Server response is too large")
                }
                onBytes(0L, total)
                // Wire counter first (progress), decompressed
                // counter second (zip-bomb ceiling only).
                val wire = CountingInputStream(
                    body.byteStream(), maxBytes, job,
                ) { received -> onBytes(received, total) }
                val counting = CountingInputStream(
                    maybeDecompress(wire, response.header("Content-Encoding")),
                    maxBytes, job,
                ) { received -> onDecompressed(received) }
                val result = try {
                    // 128 KB read-ahead: the streaming parser
                    // otherwise pulls through gzip + counting
                    // layers in small InputStreamReader fills,
                    // stalling the socket between parse bursts.
                    parser(java.io.BufferedInputStream(counting, 256 * 1024))
                } catch (e: InvalidCatalogDataException) {
                    throw ApiException(
                        "$label: server did not return valid data " +
                            "(HTTP ${response.code}, content-type " +
                            "${response.header("Content-Type") ?: "unknown"}, " +
                            "starts with ${e.firstCharClass})"
                    )
                }
                onBytes(wire.total, if (total > 0) total else wire.total)
                onDecompressed(counting.total)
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
        onDecompressed: (Long) -> Unit = {},
        parser: (JsonElement) -> T,
    ): T {
        val tmp = withContext(Dispatchers.IO) {
            File.createTempFile("streamora-legacy-", ".json")
        }
        try {
            // Audit2 #13: cap DURING the copy, not after a
            // catalog-sized download already hit disk.
            getParsed(
                url, label, onBytes = onBytes,
                onDecompressed = onDecompressed,
                maxBytes = MAX_LEGACY_BYTES,
            ) { input ->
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
    fun legacyArray(root: JsonElement): JsonArray = when (root) {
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

    /** One retry for transient network/5xx/429 failures.
     *  Honors Retry-After (bounded 30s); [mayRetry] lets the
     *  catalog path skip a second full download when substantial
     *  bytes already arrived and the legacy fallback is next. */
    private suspend fun <T> withRetry(
        mayRetry: () -> Boolean = { true },
        block: suspend () -> T,
    ): T {
        var lastError: Throwable? = null
        repeat(2) { attempt ->
            try {
                return block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                lastError = e
                val retryable = e is IOException ||
                    (e is ApiException &&
                        (e.httpCode in 500..599 || e.httpCode == 429))
                if (!retryable || attempt == 1 || !mayRetry()) throw e
                val wait = (e as? ApiException)?.retryAfterMs ?: 0L
                delay(
                    if (wait > 0) wait.coerceAtMost(30_000L)
                    else 1_500L,
                )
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
        val response = getTextWithMeta(
            apiUrl(profile, password, action, extra),
            label,
            secrets = listOf(profile.username, password),
        )
        val text = response.text
        return withContext(Dispatchers.Default) { JsonUtil.parseOrNull(text) }
            ?: run {
                if (LoginDiagnostics.isHtml(response.contentType, text)) {
                    val diagnostic = LoginDiagnostics.fromResponse(
                        httpCode = response.httpCode,
                        contentType = response.contentType,
                        finalHost = response.finalHost,
                        redirectCount = response.redirectCount,
                        serverHeader = response.serverHeader,
                        cloudflareRayPresent = response.cloudflareRayPresent,
                        body = text,
                        firstCharClass = firstCharClass(text),
                        secrets = listOf(profile.username, password),
                    )
                    throw LoginHtmlException(
                        "$label: server returned an HTML page instead of Xtream data. " +
                            diagnostic.summary(),
                        diagnostic,
                    )
                }
                throw ApiException(
                    "$label: server did not return valid data " +
                        "(HTTP ${response.httpCode}, content-type " +
                        "${response.contentType ?: "unknown"}, final host " +
                        "${response.finalHost}, redirects ${response.redirectCount}, " +
                        "starts with ${firstCharClass(text)}). Check the server address."
                )
            }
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
        // Audit2 #14: no auth AND no status is not a login —
        // some error shapes carry user_info with neither. Panels
        // omitting auth but returning a status still pass.
        if (authRaw.isBlank() &&
            userInfo.str("status").isBlank()
        ) {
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

    /**
     * Authenticate for Test connection. When [allowBackup] is true and the
     * user entered a distinct backup server, a primary failure is followed
     * by one backup attempt and labelled in the outcome. Alternate-UA
     * retries pass allowBackup=false so they stay on the same host only.
     */
    suspend fun authenticateWithBackup(
        profile: Profile,
        password: String,
        allowBackup: Boolean,
    ): AuthTestOutcome {
        try {
            return AuthTestOutcome(authenticate(profile, password), viaBackup = false)
        } catch (primary: CancellationException) {
            throw primary
        } catch (primary: Exception) {
            val canFailover = allowBackup &&
                profile.backupServer.isNotBlank() &&
                !profile.backupServer.equals(profile.server, ignoreCase = true)
            if (!canFailover) throw primary
            try {
                return AuthTestOutcome(
                    account = authenticate(profile.copy(server = profile.backupServer), password),
                    viaBackup = true,
                    primaryErrorMessage = primary.message,
                )
            } catch (backup: CancellationException) {
                throw backup
            } catch (backup: Exception) {
                val combined = (primary.message ?: "Primary server failed") +
                    " Backup server also failed: " +
                    (backup.message ?: "connection failed")
                if (primary is LoginHtmlException) {
                    throw LoginHtmlException(combined, primary.diagnostic)
                }
                throw ApiException(combined)
            }
        }
    }

    /** Epoch seconds from int/string/ms/date-string/null, never throws. */
    fun parseEpochLoose(raw: String): Long {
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
    fun backdropCandidates(o: JsonObject?): List<String> {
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

    fun normalizeBackdropUrl(raw: String): String {
        val url = raw.trim()
        return when {
            url.isBlank() || url.equals("null", ignoreCase = true) -> ""
            url.startsWith("http://", true) || url.startsWith("https://", true) -> url
            url.startsWith("//") -> "https:$url"
            url.startsWith("/") -> "https://image.tmdb.org/t/p/w1280$url"
            else -> ""
        }
    }

    fun parseCategories(arr: JsonArray, type: ContentType): List<Category> =
        arr.mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            val id = o.firstStr("category_id", "id")
            val name = o.str("category_name")
            if (id.isBlank() || name.isBlank()) null else Category(id, name, type)
        }

    fun parseStreams(arr: JsonArray, type: ContentType): List<StreamItem> =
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
                icon = CatalogQuery.normalizeArtUrl(
                    o.firstStr("stream_icon", "cover", "movie_image"),
                ),
                categoryId = o.str("category_id").ifBlank {
                    o["category_ids"].arr().firstOrNull()
                        ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                        .orEmpty()
                },
                categoryIds = o["category_ids"].arr().mapNotNull {
                    (it as? kotlinx.serialization.json.JsonPrimitive)
                        ?.content?.takeIf { v -> v.isNotBlank() }
                }.distinct(),
                directUrl = o.str("direct_source").takeIf {
                    it.startsWith("http://", true) ||
                        it.startsWith("https://", true)
                }.orEmpty().take(2_048),
                type = type,
                ext = o.str("container_extension"),
                rating = CatalogQuery.normalizeRating(
                    JsonUtil.ratingDouble(o.str("rating")),
                ),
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
                isAdult = o.bool("is_adult"),
                canonicalId = CanonicalId.fromFields(
                    mapOf(
                        "imdb_id" to o.firstStr(
                            "imdb_id", "imdb", "imdbId", "imdb_code",
                        ),
                        "tmdb_id" to o.firstStr(
                            "tmdb_id", "tmdb", "tmdbId", "themoviedb_id",
                        ),
                    ),
                    type,
                ),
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
        onDecompressed: (Long) -> Unit = {},
        onCompleteBytes: (Long) -> Unit = {},
        streamParse: (InputStream) -> T,
        legacyParse: (JsonElement) -> T,
        isEmpty: (T) -> Boolean,
    ): T {
        var received = 0L
        val streamingError: Throwable = try {
            // Audit2 #13: after substantial bytes, a retry is a
            // second full section download; the legacy fallback
            // is already the second attempt. Bound total work.
            val result = withRetry(mayRetry = { received < 2_000_000L }) {
                getParsed(
                    url, label,
                    onBytes = { r, t ->
                        received = r
                        onBytes(r, t)
                    },
                    onDecompressed = onDecompressed,
                ) { input -> streamParse(input) }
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
        // Audit2 #13: HTTP 429/5xx will not succeed by
        // immediately re-downloading the same URL through the
        // legacy parser; surface the error (previous-section
        // fallback in fetchCatalog still applies).
        if (streamingError is ApiException &&
            (streamingError.httpCode == 429 ||
                streamingError.httpCode in 500..599)
        ) {
            throw streamingError
        }
        return try {
            var legacyReceived = 0L
            val result = getLegacyParsed(
                url, label,
                onBytes = { r, t ->
                    legacyReceived = r
                    onBytes(r, t)
                },
                onDecompressed = onDecompressed,
                parser = legacyParse,
            )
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
     * Fetch the whole catalog sequentially — Live TV, then Movies,
     * then Series, one by one as Mohammed wants — streaming each
     * section straight from the network (see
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
        onItems: (step: String, count: Int) -> Unit = { _, _ -> },
        onDecompressed: (step: String, bytes: Long) -> Unit = { _, _ -> },
        onSectionBytes: (step: String, bytes: Long) -> Unit = { _, _ -> },
        onSectionDecompressed: (step: String, bytes: Long) -> Unit = { _, _ -> },
        onWarning: (message: String) -> Unit = {},
        onPartial: (Catalog) -> Unit = {},
    ): Catalog {

        val usedFallback = java.util.concurrent.atomic.AtomicBoolean(false)
        suspend fun categories(
            step: String,
            action: String,
            type: ContentType,
            fallback: List<Category>?,
        ): List<Category> = try {
            val result = fetchWithLegacyFallback(
                label = "${type.name.lowercase().replaceFirstChar { it.uppercase() }} categories",
                url = apiUrl(profile, password, action),
                onBytes = { received, total ->
                    onBytes(step, received, total)
                },
                onDecompressed = { bytes ->
                    onDecompressed(step, bytes)
                    onSectionDecompressed(step, bytes)
                },
                onCompleteBytes = { bytes ->
                    onSectionBytes(step, bytes)
                },
                streamParse = { input ->
                    CatalogStreamParser.parseCategoriesResult(
                        input, type,
                    ) { count -> onItems(step, count) }
                },
                legacyParse = { root ->
                    CatalogStreamParser.ParseResult(
                        parseCategories(legacyArray(root), type),
                        truncated = false,
                    )
                },
                isEmpty = { it.items.isEmpty() },
            )
            // Audit2 #11/#12: empty or truncated categories must
            // not silently replace a good previous list.
            if ((result.items.isEmpty() || result.truncated) &&
                !fallback.isNullOrEmpty()
            ) {
                throw ApiException("categories returned incomplete")
            }
            if (result.truncated) usedFallback.set(true)
            onProgress(step, result.items.size)
            result.items
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (fallback != null) {
                usedFallback.set(true)
                onWarning(
                    "Categories could not refresh — kept your " +
                        "previous categories."
                )
                onProgress(step, fallback.size)
                fallback
            } else throw e
        }

        suspend fun section(
            step: String,
            label: String,
            action: String,
            type: ContentType,
            fallback: List<StreamItem>?,
        ): List<StreamItem> = try {
            val result = fetchWithLegacyFallback(
                label = label,
                url = apiUrl(profile, password, action),
                onBytes = { received, total -> onBytes(step, received, total) },
                onDecompressed = { bytes ->
                    onDecompressed(step, bytes)
                    onSectionDecompressed(step, bytes)
                },
                onCompleteBytes = { bytes -> onSectionBytes(step, bytes) },
                streamParse = { input ->
                    CatalogStreamParser.parseStreamsResult(
                        input, type,
                    ) { count -> onItems(step, count) }
                },
                legacyParse = { root ->
                    CatalogStreamParser.ParseResult(
                        parseStreams(legacyArray(root), type),
                        truncated = false,
                    )
                },
                isEmpty = { it.items.isEmpty() },
            )
            val items = result.items
            if (items.isEmpty() && !fallback.isNullOrEmpty()) {
                throw ApiException("$label returned empty")
            }
            // Audit2 #12: truncated section never counts fresh;
            // previous data wins when it exists.
            if (result.truncated && !fallback.isNullOrEmpty()) {
                throw ApiException("$label returned incomplete data")
            }
            if (result.truncated) {
                usedFallback.set(true)
                onWarning(
                    "$label arrived incomplete — showing what " +
                        "loaded; refresh will retry."
                )
            }
            onProgress(step, items.size)
            items
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (fallback != null) {
                usedFallback.set(true)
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

        // Sequential provider fetch (Mohammed 2026-12-30):
        // Live finishes, then Movies, then Series — each row
        // has its own honest percent and only one section is
        // active at a time. Same exact refresh design.
        // Speed: only the tiny next-section CATEGORIES
        // request prefetches in the background while the
        // current section downloads/parses; the next
        // section's streams never start early, its row stays
        // Waiting, and its percent is suppressed until its
        // turn (ViewModel future-section guard). Categories
        // latency was pure dead time between sections.
        // History audit (v1.2.388): the original pipeline
        // (<=v1.2.378) was sequential downloads with enrich
        // AFTER all downloads; v1.2.383 moved Movies enrich
        // between Movies and Series, so Series waited for
        // enrich too. Movies enrich now overlaps the Series
        // download (CPU vs network), restoring the old
        // total without parallel section downloads.
        return coroutineScope {
        // Auth + all tiny category requests overlap the Live
        // download. Section STREAMS stay strictly sequential
        // Live -> Movies -> Series (Mohammed's order/design);
        // only dead latency before/between sections is removed.
        // Future category bytes count toward honest overall,
        // rows stay Waiting until their section's turn.
        val accountDeferred = async(Dispatchers.IO) {
            authenticate(profile, password).also {
                onProgress("account", 0)
            }
        }
        val liveCatsDeferred = async(Dispatchers.IO) {
            categories(
                "liveCats", "get_live_categories",
                ContentType.LIVE, previous?.liveCategories,
            )
        }
        val vodCatsDeferred = async(Dispatchers.IO) {
            categories(
                "vodCats", "get_vod_categories", ContentType.VOD,
                previous?.vodCategories,
            )
        }
        val seriesCatsDeferred = async(Dispatchers.IO) {
            categories(
                "seriesCats", "get_series_categories",
                ContentType.SERIES, previous?.seriesCategories,
            )
        }
        val live = section(
            "live", "Live TV", "get_live_streams",
            ContentType.LIVE, previous?.live,
        )
        val liveCats = liveCatsDeferred.await()
        val account = accountDeferred.await()
        if (shouldPublishPartial(previous)) {
            onPartial(
                partialCatalog(
                    account, liveCategories = liveCats, live = live,
                )
            )
        }
        val vodCats = vodCatsDeferred.await()
        val vodRaw = section(
            "vod", "Movies", "get_vod_streams",
            ContentType.VOD, previous?.vod,
        )
        onProgress("enrichVod", -1)
        // Enrich overlaps the Series download below instead
        // of blocking it (see history audit above). The
        // Movies row holds at 99 until enrich lands, exactly
        // as before; Series percent is its own download.
        val vodDeferred = async(Dispatchers.Default) {
            CanonicalId.enrich(vodRaw) { done, total ->
                onBytes("enrichVod", done.toLong(), total.toLong())
            }.also {
                onProgress("enrichVod", it.size)
            }
        }
        val seriesCats = seriesCatsDeferred.await()
        val seriesRaw = section(
            "series", "Series", "get_series",
            ContentType.SERIES, previous?.series,
        )
        onProgress("enrichSeries", -1)
        // Series enrich overlaps Movies enrich completion /
        // partial publish instead of starting after them.
        val seriesDeferred = async(Dispatchers.Default) {
            CanonicalId.enrich(seriesRaw) { done, total ->
                onBytes("enrichSeries", done.toLong(), total.toLong())
            }.also {
                onProgress("enrichSeries", it.size)
            }
        }
        val vod = vodDeferred.await()
        if (shouldPublishPartial(previous)) {
            val partial = withContext(Dispatchers.Default) {
                partialCatalog(
                    account,
                    liveCategories = liveCats, live = live,
                    vodCategories = vodCats, vod = vod,
                )
            }
            onPartial(partial)
        }
        val series = seriesDeferred.await()
        val enriched = vod to series
        Catalog(
            liveCategories = liveCats,
            vodCategories = vodCats,
            seriesCategories = seriesCats,
            live = live,
            vod = enriched.first,
            series = enriched.second,
            account = account,
            // A catalog with any fallen-back section is NOT fresh:
            // keep the previous timestamp so auto-refresh retries
            // soon instead of waiting a full interval.
            fetchedAt = if (usedFallback.get()) {
                previous?.fetchedAt ?: System.currentTimeMillis()
            } else System.currentTimeMillis(),
        )
        }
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
            durationSecs = info.long("duration_secs").takeIf { it > 0 }
                ?: parseDurationSecs(
                    info.firstStr(
                        "duration", "runtime",
                        "episode_run_time", "duration_mins",
                    ),
                ).takeIf { it > 0 } ?: item.durationSecs,
            trailer = info.str("youtube_trailer").ifBlank { item.trailer },
            icon = CatalogQuery.normalizeArtUrl(
                info.firstStr("movie_image", "cover_big"),
            ).ifBlank { item.icon },
            backdrop = CatalogQuery.chooseBackdrop(
                backdropCandidates(info) + listOf(item.backdrop),
                info.firstStr("movie_image", "cover_big").ifBlank { item.icon },
            ),
            canonicalId = item.canonicalId.ifBlank {
                CanonicalId.fromFields(
                    mapOf(
                        "imdb_id" to info.firstStr(
                            "imdb_id", "imdb", "imdbId", "imdb_code",
                        ),
                        "tmdb_id" to info.firstStr(
                            "tmdb_id", "tmdb", "tmdbId", "themoviedb_id",
                        ),
                    ),
                    item.type,
                )
            },
        )
    }

    suspend fun seriesInfo(profile: Profile, password: String, item: StreamItem): SeriesDetail {
        val root = apiJson(profile, password, "get_series_info", mapOf("series_id" to item.id)).obj()
            ?: throw ApiException("Could not load series info")
        return parseSeriesDetail(root, item)
    }

    /**
     * Parse get_series_info tolerantly (v1.2.133). Panels return
     * episodes in several shapes and the old parser only handled
     * season -> array, so a 4K copy whose episodes arrived as
     * season -> {episodeId -> episode} (or a flat list, or season
     * groups) showed "Season 1 · 0 episodes". Shapes handled:
     *  - "episodes": {"1": [ep, ...], "2": [...]}        (classic)
     *  - "episodes": {"1": {"101": ep, ...}, ...}        (id-keyed)
     *  - "episodes": {"101": ep, ...}                    (flat id-keyed)
     *  - "episodes": [ep, ...]                           (flat list)
     *  - "episodes": [{"season_number":1,"episodes":[...]}]
     *  - episodes nested under "info" instead of the root.
     * Episode fields accept the alias spellings panels use
     * (episode_id/stream_id, episode_number, season_number...),
     * and season/episode fall back to an SxxExx token in the title.
     * Seasons with no episodes are only listed when NO episode
     * parsed at all, so metadata can't invent empty seasons.
     */
    fun parseSeriesDetail(root: JsonObject, item: StreamItem): SeriesDetail {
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
            icon = CatalogQuery.normalizeArtUrl(
                info.firstStr("cover", "cover_big"),
            ).ifBlank { item.icon },
            backdrop = CatalogQuery.chooseBackdrop(
                backdropCandidates(info) + listOf(item.backdrop),
                info.firstStr("cover", "cover_big").ifBlank { item.icon },
            ),
            canonicalId = item.canonicalId.ifBlank {
                CanonicalId.fromFields(
                    mapOf(
                        "imdb_id" to info.firstStr(
                            "imdb_id", "imdb", "imdbId", "imdb_code",
                        ),
                        "tmdb_id" to info.firstStr(
                            "tmdb_id", "tmdb", "tmdbId", "themoviedb_id",
                        ),
                    ),
                    item.type,
                )
            },
        ) else item

        val episodes = mutableListOf<Episode>()
        val seenIds = HashSet<String>()
        fun addEpisode(o: JsonObject, groupSeason: Int?) {
            val id = o.firstStr("id", "episode_id", "stream_id", "episodeId")
            if (id.isBlank() || !seenIds.add(id)) return
            val title = o.firstStr("title", "name", "episode_title")
            val code = Regex("""(?i)\bS(\d{1,2})[\s._-]*E(\d{1,3})\b""")
                .find(title)
            // Audit2 #15: explicit season 0 (specials) is a
            // real season, not Season 1. Presence of the field
            // distinguishes explicit 0 from missing.
            val season = listOf("season", "season_number", "season_num")
                .firstNotNullOfOrNull { key ->
                    o.str(key).takeIf { it.isNotBlank() }
                        ?.let { o.int(key) }
                }
                ?: groupSeason
                ?: code?.groupValues?.get(1)?.toIntOrNull()
                ?: 1
            val episodeNum = listOf(
                "episode_num", "episode_number", "episode", "ep_num", "number",
            ).firstNotNullOfOrNull { o.int(it).takeIf { n -> n > 0 } }
                ?: code?.groupValues?.get(2)?.toIntOrNull()
                ?: 0
            val epInfo = o["info"].obj()
            episodes.add(
                Episode(
                    id = id,
                    title = title.ifBlank { "Episode $episodeNum" },
                    season = season,
                    episodeNum = episodeNum,
                    ext = o.firstStr("container_extension", "extension")
                        .ifBlank { "mp4" },
                    plot = epInfo?.str("plot").orEmpty()
                        .ifBlank { o.str("plot") },
                    durationSecs = (epInfo?.long("duration_secs") ?: 0L)
                        .takeIf { it > 0 } ?: o.long("duration_secs"),
                    icon = normalizeStillUrl(
                        epInfo?.firstStr(
                            "movie_image", "cover_big", "cover",
                            "stream_icon", "backdrop_path",
                            "still_path", "thumbnail", "image",
                        ).orEmpty().ifBlank {
                            o.firstStr(
                                "movie_image", "cover_big", "cover",
                                "stream_icon", "backdrop_path",
                                "still_path", "thumbnail", "image",
                            )
                        },
                    ),
                    releaseDate = epInfo?.firstStr("releasedate", "release_date")
                        .orEmpty()
                        .ifBlank { o.firstStr("releasedate", "release_date") },
                    rating = CatalogQuery.normalizeRating(
                        (epInfo?.double("rating") ?: 0.0)
                            .takeIf { it > 0 } ?: o.double("rating"),
                    ),
                )
            )
        }

        fun looksLikeEpisode(o: JsonObject): Boolean =
            o.firstStr("id", "episode_id", "stream_id", "episodeId")
                .isNotBlank() &&
                (o.str("title").isNotBlank() || o.str("name").isNotBlank() ||
                    o.int("episode_num") > 0 || o.int("episode_number") > 0 ||
                    o["info"] != null || o.str("container_extension").isNotBlank())

        fun seasonFromKey(key: String): Int? {
            Regex("""(?i)season[\s._-]*(\d{1,2})""").find(key)
                ?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
            val digits = key.filter { it.isDigit() }
            // A bare key is a season only when small; long numeric
            // keys are episode ids in the flat id-keyed shape.
            return digits.toIntOrNull()?.takeIf {
                digits.length <= 2 && it in 0..99
            }
        }

        fun walk(node: JsonElement?, groupSeason: Int?) {
            when (node) {
                is JsonArray -> node.forEach { walk(it, groupSeason) }
                is JsonObject -> {
                    val nested = node["episodes"]
                    when {
                        nested != null && !looksLikeEpisode(node) -> {
                            val season = listOf(
                                "season_number", "season", "season_num", "number",
                            ).firstNotNullOfOrNull { key ->
                                node.str(key).takeIf { it.isNotBlank() }
                                    ?.let { node.int(key) }
                            } ?: groupSeason
                            walk(nested, season)
                        }
                        looksLikeEpisode(node) -> addEpisode(node, groupSeason)
                        else -> node.entries.forEach { (key, value) ->
                            walk(value, seasonFromKey(key) ?: groupSeason)
                        }
                    }
                }
                else -> Unit
            }
        }
        walk(root["episodes"] ?: info?.get("episodes"), null)

        val sorted = episodes.sortedWith(
            compareBy({ it.season }, { it.episodeNum }, { it.title }),
        )
        val seasons = if (sorted.isNotEmpty()) {
            sorted.map { it.season }.distinct().sorted()
        } else {
            // No episodes parsed: keep the panel's season metadata
            // so the picker still reflects what the server claims.
            val meta = sortedSetOf<Int>()
            fun collectSeasons(node: JsonElement?) {
                when (node) {
                    is JsonArray -> node.forEach { collectSeasons(it) }
                    is JsonObject -> {
                        listOf("season_number", "season", "number")
                            .firstNotNullOfOrNull { key ->
                                node.str(key).takeIf { it.isNotBlank() }
                                    ?.let { node.int(key) }
                            }?.let { meta.add(it) }
                        node.values.forEach { collectSeasons(it) }
                    }
                    else -> Unit
                }
            }
            collectSeasons(root["seasons"] ?: info?.get("seasons"))
            meta.toList()
        }
        return SeriesDetail(item = enriched, seasons = seasons, episodes = sorted)
    }


    // ---- Cast / director parsing (every shape Xtream panels return) ----

    /** Episode still URL: TMDB paths ("/abc.jpg") get the CDN host. */
    fun normalizeStillUrl(raw: String): String {
        val url = raw.trim()
        return when {
            url.isBlank() || url.equals("null", ignoreCase = true) -> ""
            url.startsWith("http://", true) ||
                url.startsWith("https://", true) -> url
            url.startsWith("//") -> "https:$url"
            url.startsWith("/") -> "https://image.tmdb.org/t/p/w780$url"
            else -> ""
        }
    }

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
    fun parseCast(info: JsonObject?): List<CastMember> {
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

    fun parseDirectorNames(info: JsonObject?): List<String> {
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

    fun decodeEpgText(raw: String): String {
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

    /**
     * [naiveZone] interprets offset-less panel timestamps.
     * Panels send naive times in the SERVER timezone; until the
     * auth response timezone is plumbed through, the device zone
     * remains the default (Mohammed's provider is same-zone),
     * but the seam exists and is tested (deferred EPG item).
     */
    fun parseEpg(
        listings: JsonArray,
        naiveZone: java.util.TimeZone =
            java.util.TimeZone.getDefault(),
    ): List<EpgProgram> =
        listings.mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            var start = o.long("start_timestamp").takeIf { it > 0 }
                ?: parseEpgDate(o.str("start"), naiveZone)
            var end = o.long("stop_timestamp").takeIf { it > 0 }
                ?: parseEpgDate(o.str("end"), naiveZone)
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

    fun parseEpgDate(
        raw: String,
        naiveZone: java.util.TimeZone =
            java.util.TimeZone.getDefault(),
    ): Long {
        if (raw.isBlank()) return 0L
        // Explicit-offset forms first (honored exactly); naive
        // forms read in [naiveZone].
        val offsetFormats = listOf(
            "yyyy-MM-dd HH:mm:ss XXX", "yyyy-MM-dd HH:mm XXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd HH:mm:ss Z",
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
        )
        for (f in offsetFormats) {
            try {
                val sdf = SimpleDateFormat(f, Locale.US)
                sdf.isLenient = false
                return (sdf.parse(raw.trim())?.time ?: 0L) / 1000
            } catch (e: Exception) {
                // try next
            }
        }
        val formats = listOf(
            "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm",
            "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd'T'HH:mm",
        )
        for (f in formats) {
            try {
                val sdf = SimpleDateFormat(f, Locale.US)
                sdf.timeZone = naiveZone
                sdf.isLenient = false
                return (sdf.parse(raw.trim())?.time ?: 0L) / 1000
            } catch (e: Exception) {
                // try next
            }
        }
        return 0L
    }

    /** Audit2 #14: M3U/XMLTV charset sniff. BOM or strict-UTF8
     *  head bytes -> UTF-8; otherwise windows-1256 (Arabic
     *  playlists that mojibake under UTF-8). Pure + tested. */
    fun sniffCharset(head: ByteArray): java.nio.charset.Charset {
        if (head.size >= 3 &&
            head[0] == 0xEF.toByte() && head[1] == 0xBB.toByte() &&
            head[2] == 0xBF.toByte()
        ) return Charsets.UTF_8
        // Trim a possibly-split trailing UTF-8 sequence.
        var end = head.size
        var back = 0
        while (end > 0 && back < 4 &&
            (head[end - 1].toInt() and 0xC0) == 0x80
        ) {
            end--; back++
        }
        if (end > 0 && (head[end - 1].toInt() and 0x80) != 0) end--
        val strict = runCatching {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(
                    java.nio.charset.CodingErrorAction.REPORT,
                )
                .onUnmappableCharacter(
                    java.nio.charset.CodingErrorAction.REPORT,
                )
                .decode(
                    java.nio.ByteBuffer.wrap(head, 0, end),
                )
            true
        }.getOrDefault(false)
        return if (strict) Charsets.UTF_8
        else java.nio.charset.Charset.forName("windows-1256")
    }

    /** Reader over [input] using the sniffed charset. */
    fun sniffedReader(input: InputStream): BufferedReader {
        val pushback = PushbackInputStream(input, 8192)
        val head = ByteArray(8192)
        var read = 0
        while (read < head.size) {
            val n = pushback.read(head, read, head.size - read)
            if (n < 0) break
            read += n
        }
        if (read > 0) pushback.unread(head, 0, read)
        return BufferedReader(
            InputStreamReader(
                pushback, sniffCharset(head.copyOf(read)),
            ),
            64 * 1024,
        )
    }

    /** Audit2 #14: M3U item type from URL shape/group/ext. */
    fun m3uType(url: String, group: String): ContentType {
        val path = url.substringBefore('?').lowercase()
        val g = group.lowercase()
        return when {
            "/series/" in path -> ContentType.SERIES
            "/movie/" in path -> ContentType.VOD
            "series" in g -> ContentType.SERIES
            "movie" in g || "film" in g || "vod" in g ->
                ContentType.VOD
            path.endsWith(".mkv") || path.endsWith(".mp4") ||
                path.endsWith(".avi") || path.endsWith(".mov") ->
                ContentType.VOD
            else -> ContentType.LIVE
        }
    }

    /** Stable M3U identity (SHA-256, not 32-bit hashCode). */
    fun m3uId(url: String, name: String, group: String): String {
        val digest = java.security.MessageDigest
            .getInstance("SHA-256")
            .digest("$url|$name|$group".toByteArray(Charsets.UTF_8))
        return "m3u_" + digest.joinToString("") {
            "%02x".format(it)
        }.take(16)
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
    ): Catalog {
        // Local M3U file profile (imported file copied into app
        // storage): read from disk, no network, no retry loop.
        if (url.startsWith("file://")) {
            return withContext(Dispatchers.IO) {
                val file = File(
                    java.net.URI(url).path ?: url.removePrefix("file://")
                )
                if (!file.isFile) {
                    throw ApiException(
                        "Playlist file is missing — re-import it " +
                            "in Manage profiles"
                    )
                }
                onBytes(file.length(), file.length())
                file.inputStream().use { input ->
                    parseM3uLines(sniffedReader(input).lineSequence())
                }
            }
        }
        return withRetry {
            getParsed(url, label = "Playlist", onBytes = onBytes) { input ->
                parseM3uLines(sniffedReader(input).lineSequence())
            }
        }
    }

    fun parseM3u(text: String): Catalog = parseM3uLines(text.lineSequence())

    /** XMLTV guide for an M3U channel (x-tvg-url + tvg-id). */
    suspend fun fetchXmltvEpg(
        epgUrl: String,
        channelId: String,
        limit: Int = 48,
        includePast: Boolean = false,
    ): List<EpgProgram> {
        if (epgUrl.isBlank() || channelId.isBlank()) return emptyList()
        return runCatching {
            getParsed(epgUrl, label = "EPG") { input ->
                M3uEpg.parseProgrammes(
                    sniffedReader(input).lineSequence(),
                    channelId,
                    limit,
                    includePast = includePast,
                )
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Whole XMLTV guide in one streaming pass (Batch B): the
     * channel drawer needs now/next for many channels and the
     * catch-up browser needs past programmes — fetching the guide
     * once per channel would re-download a multi-MB file per row.
     * Only programmes overlapping the archive window are retained.
     */
    suspend fun fetchXmltvGuide(
        epgUrl: String,
        fromEpochSec: Long,
        toEpochSec: Long,
    ): Map<String, List<EpgProgram>> {
        if (epgUrl.isBlank()) return emptyMap()
        return runCatching {
            getParsed(epgUrl, label = "EPG") { input ->
                M3uEpg.parseGuide(
                    sniffedReader(input).lineSequence(),
                    fromEpochSec,
                    toEpochSec,
                )
            }
        }.getOrDefault(emptyMap())
    }

    fun parseM3uLines(lines: Sequence<String>): Catalog {
        var sawExtinf = false
        val items = mutableListOf<StreamItem>()
        val categoryNames = linkedMapOf<ContentType, LinkedHashSet<String>>()
        var unsupported = 0
        var epgUrl = ""
        var extGroup = ""
        var pendingName = ""
        var pendingLogo = ""
        var pendingGroup = ""
        var pendingTvgId = ""
        var pendingCatchupDays = 0
        var pendingCatchupType = ""
        var pendingCatchupSource = ""
        var pendingCatchupCorrection = 0.0
        // #EXTM3U header catch-up defaults (channel attrs win).
        var headerCatchupDays = 0
        var headerCatchupType = ""
        var headerCatchupSource = ""
        var headerCatchupCorrection = 0.0
        var pendingHeaders = linkedMapOf<String, String>()
        val seenIds = mutableMapOf<String, Int>()
        for (rawLine in lines) {
            val line = rawLine.trim()
            when {
                line.startsWith("#EXTM3U", ignoreCase = true) -> {
                    if (epgUrl.isBlank()) {
                        epgUrl = listOf("x-tvg-url", "url-tvg", "tvg-url")
                            .firstNotNullOfOrNull { name ->
                                attr(line, name).takeIf { it.isNotBlank() }
                            }
                            ?.substringBefore(' ')
                            ?.substringBefore(',')
                            .orEmpty()
                    }
                    headerCatchupType = catchupTypeAttr(line)
                    headerCatchupSource = catchupSourceAttr(line)
                    headerCatchupDays = catchupDaysAttr(line)
                    headerCatchupCorrection =
                        attr(line, "catchup-correction")
                            .toDoubleOrNull() ?: 0.0
                }
                line.startsWith("#EXTGRP:", ignoreCase = true) -> {
                    extGroup = line.substringAfter(':').trim()
                }
                line.startsWith("#EXTVLCOPT:", ignoreCase = true) ||
                    line.startsWith("#KODIPROP:", ignoreCase = true) -> {
                    parseHeaderOption(line.substringAfter(':'))
                        .forEach { (k, v) -> pendingHeaders[k] = v }
                }
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    sawExtinf = true
                    // Headers belong to one channel; a new EXTINF
                    // starts fresh so they never leak to the next.
                    pendingHeaders = linkedMapOf()
                    pendingName = extinfName(line)
                    pendingLogo = attr(line, "tvg-logo")
                    pendingGroup = attr(line, "group-title")
                    pendingTvgId = attr(line, "tvg-id")
                    // Catch-up (Batch B): mode + source template
                    // are kept, not just the day count, so M3U
                    // archive programmes are actually playable.
                    // Header (#EXTM3U) values are the defaults.
                    pendingCatchupType = catchupTypeAttr(line)
                        .ifBlank { headerCatchupType }
                    pendingCatchupSource = catchupSourceAttr(line)
                        .ifBlank { headerCatchupSource }
                    pendingCatchupCorrection =
                        attr(line, "catchup-correction")
                            .toDoubleOrNull() ?: headerCatchupCorrection
                    val catchupDays = catchupDaysAttr(line)
                        .takeIf { it > 0 } ?: headerCatchupDays
                    pendingCatchupDays = when {
                        pendingCatchupType
                            .equals("none", ignoreCase = true) -> 0
                        catchupDays > 0 -> catchupDays
                        pendingCatchupType.isNotBlank() ||
                            pendingCatchupSource.isNotBlank() -> 7
                        else -> 0
                    }
                    if (pendingCatchupDays == 0) {
                        pendingCatchupType = ""
                        pendingCatchupSource = ""
                    }
                    if (pendingName.isBlank()) pendingName = attr(line, "tvg-name")
                }
                line.isNotEmpty() && !line.startsWith("#") &&
                    (line.startsWith("http://", true) ||
                        line.startsWith("https://", true) ||
                        line.startsWith("rtmp://", true) ||
                        line.startsWith("rtsp://", true)) -> {
                    // Audit2 #14: no RTMP/RTSP engine is bundled;
                    // drop honestly instead of dead channels.
                    if (line.startsWith("rtmp://", true) ||
                        line.startsWith("rtsp://", true)
                    ) {
                        unsupported++
                        pendingName = ""; pendingGroup = ""
                        pendingHeaders = linkedMapOf()
                    } else {
                    // Pipe headers: url|User-Agent=..&Referer=..
                    val pipe = line.indexOf('|')
                    val streamUrl =
                        if (pipe > 0) line.substring(0, pipe) else line
                    if (pipe > 0) {
                        parseHeaderOption(
                            "inputstream.adaptive.stream_headers=" +
                                line.substring(pipe + 1),
                        ).forEach { (k, v) ->
                            if (k !in pendingHeaders) {
                                pendingHeaders[k] = v
                            }
                        }
                    }
                    val group = pendingGroup.ifBlank { extGroup }
                        .ifBlank { "Playlist" }
                    val itemType = m3uType(streamUrl, group)
                    categoryNames.getOrPut(itemType) {
                        linkedSetOf()
                    }.add(group)
                    val displayName = pendingName.ifBlank { "Channel" }
                    val baseId = m3uId(streamUrl, displayName, group)
                    val dup = seenIds.getOrDefault(baseId, 0)
                    seenIds[baseId] = dup + 1
                    items.add(
                        StreamItem(
                            id = if (dup == 0) baseId else "${baseId}_$dup",
                            name = displayName,
                            icon = pendingLogo,
                            categoryId = group,
                            type = itemType,
                            directUrl = streamUrl,
                            epgChannelId = pendingTvgId,
                            tvArchive = pendingCatchupDays > 0,
                            archiveDurationDays = pendingCatchupDays,
                            catchupType = pendingCatchupType,
                            catchupSource = pendingCatchupSource,
                            catchupCorrectionHours =
                                pendingCatchupCorrection,
                            isAdult = AdultFilter.isAdult(
                                pendingName.ifBlank { "Channel" },
                            ) || AdultFilter.isAdultCategory(group),
                            httpHeaders = pendingHeaders.toMap(),
                        )
                    )
                    pendingName = ""; pendingLogo = ""; pendingGroup = ""
                    pendingTvgId = ""; pendingCatchupDays = 0
                    pendingCatchupType = ""; pendingCatchupSource = ""
                    pendingCatchupCorrection = 0.0
                    pendingHeaders = linkedMapOf()
                    }
                }
            }
        }
        if (!sawExtinf) throw ApiException("That URL did not return an M3U playlist")
        if (items.isEmpty()) {
            throw ApiException(
                if (unsupported > 0) {
                    "That playlist only has RTMP/RTSP streams, " +
                        "which Streamora cannot play"
                } else {
                    "No channels found in that playlist"
                }
            )
        }
        fun cats(type: ContentType) =
            categoryNames[type].orEmpty()
                .map { Category(it, it, type) }
        return Catalog(
            liveCategories = cats(ContentType.LIVE),
            vodCategories = cats(ContentType.VOD),
            seriesCategories = cats(ContentType.SERIES),
            live = items.filter { it.type == ContentType.LIVE },
            vod = items.filter { it.type == ContentType.VOD },
            series = items.filter { it.type == ContentType.SERIES },
            fetchedAt = System.currentTimeMillis(),
            epgUrl = epgUrl,
        )
    }

    /**
     * #EXTVLCOPT / #KODIPROP header options. Only an allowlist is
     * kept (User-Agent / Referer / Origin / Cookie); anything else
     * (license keys, DRM props) is ignored and never stored.
     */
    fun parseHeaderOption(option: String): Map<String, String> {
        val key = option.substringBefore('=').trim().lowercase()
        val value = option.substringAfter('=', "").trim()
        if (value.isBlank()) return emptyMap()
        fun clean(v: String): String =
            v.replace("\r", "").replace("\n", "").take(1024)
        return when (key) {
            "http-user-agent", "user-agent" ->
                mapOf("User-Agent" to clean(value))
            "http-referrer", "http-referer", "referer", "referrer" ->
                mapOf("Referer" to clean(value))
            "http-origin", "origin" -> mapOf("Origin" to clean(value))
            "http-cookie", "cookie" -> mapOf("Cookie" to clean(value))
            "inputstream.adaptive.stream_headers" -> {
                val out = linkedMapOf<String, String>()
                for (pair in value.split('&')) {
                    val name = pair.substringBefore('=').trim()
                    val v = pair.substringAfter('=', "").trim()
                    if (v.isBlank()) continue
                    when (name.lowercase()) {
                        "user-agent" -> out["User-Agent"] = clean(v)
                        "referer", "referrer" -> out["Referer"] = clean(v)
                        "origin" -> out["Origin"] = clean(v)
                        "cookie" -> out["Cookie"] = clean(v)
                    }
                }
                out
            }
            else -> emptyMap()
        }
    }

    /** catchup / catchup-type / archive-type, lowercased. */
    private fun catchupTypeAttr(line: String): String =
        listOf("catchup-type", "catchup", "archive-type")
            .firstNotNullOfOrNull { name ->
                attr(line, name).takeIf { it.isNotBlank() }
            }?.lowercase().orEmpty()

    /** catchup-source / archive-source template (may hold credentials). */
    private fun catchupSourceAttr(line: String): String =
        listOf("catchup-source", "archive-source")
            .firstNotNullOfOrNull { name ->
                attr(line, name).takeIf { it.isNotBlank() }
            }.orEmpty()

    /** catchup-days / catchup_days / tvg-rec day count. */
    private fun catchupDaysAttr(line: String): Int =
        listOf("catchup-days", "catchup_days", "tvg-rec")
            .firstNotNullOfOrNull { name ->
                attr(line, name).toIntOrNull()?.takeIf { it > 0 }
            } ?: 0

    private fun attr(line: String, name: String): String {
        // Known names hit the precompiled shared map; an
        // unknown name (future caller) compiles uncached
        // rather than mutating shared state.
        val regex = ATTR_REGEXES[name] ?: attrRegex(name)
        val match = regex.find(line) ?: return ""
        return match.groupValues.drop(1)
            .firstOrNull { it.isNotEmpty() }?.trim().orEmpty()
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

package com.neo.novastream.player

import android.content.Context
import android.net.wifi.WifiManager
import android.os.PowerManager
import com.neo.novastream.data.PlaybackNet
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Phone relay for DLNA casting (v1.2.95).
 *
 * v1.2.94 fixed the metadata Samsung checks, yet Mohammed's TV
 * still showed its generic error dialog. That means the failure
 * is in the fetch itself: with plain DLNA the TV downloads the
 * Xtream URL directly, and IPTV servers routinely reject that —
 * the TV's user-agent is not the app's, redirects to a CDN node
 * are not followed, Range requests are ignored (Samsung needs
 * 206 + Content-Range to seek/index an MKV), or the account's
 * single connection is bound to how the phone asked.
 *
 * So the phone now relays: it fetches upstream exactly like
 * playback does (same user-agent, same per-stream headers,
 * redirects followed) and serves the TV on the LAN with proper
 * DLNA response headers (transferMode/contentFeatures), real
 * byte-range support — slicing locally when the server ignores
 * Range — and HLS playlists rewritten through the relay.
 * The credential URL never reaches the TV; the TV only sees a
 * random token path, and only LAN clients are served.
 *
 * Every step is recorded in a small diagnostics log (no URLs,
 * no credentials) so a failure says WHERE it failed: TV never
 * connected, server refused the phone, or TV fetched megabytes
 * then stopped (codec/container the TV cannot decode).
 */
object DlnaRelay {

    data class Session(val url: String, val token: String)

    data class ByteRange(val start: Long, val endInclusive: Long) {
        val length: Long get() = endInclusive - start + 1
    }

    // ---- pure helpers (unit-tested) ----

    /**
     * Parse an HTTP Range header against a known total length.
     * Returns null for no/invalid range (serve full body) and
     * throws nothing; a start beyond the end yields a range with
     * start > endInclusive so the caller can answer 416.
     */
    fun parseRange(header: String?, totalLength: Long): ByteRange? {
        if (header.isNullOrBlank() || totalLength <= 0L) return null
        val spec = header.trim()
            .removePrefix("bytes=").substringBefore(',').trim()
        val dash = spec.indexOf('-')
        if (dash < 0) return null
        val startPart = spec.substring(0, dash).trim()
        val endPart = spec.substring(dash + 1).trim()
        return if (startPart.isEmpty()) {
            // Suffix range: last N bytes.
            val suffix = endPart.toLongOrNull() ?: return null
            if (suffix <= 0L) return null
            ByteRange(
                (totalLength - suffix).coerceAtLeast(0L),
                totalLength - 1,
            )
        } else {
            val start = startPart.toLongOrNull() ?: return null
            if (start < 0L) return null
            if (start >= totalLength) {
                return ByteRange(start, totalLength - 1)
            }
            val end = endPart.toLongOrNull()
                ?.coerceIn(start, totalLength - 1)
                ?: (totalLength - 1)
            ByteRange(start, end)
        }
    }

    /** contentFeatures.dlna.org value matching our protocolInfo. */
    fun contentFeatures(isLive: Boolean): String {
        val op = if (isLive) "00" else "01"
        return "DLNA.ORG_OP=$op;DLNA.ORG_CI=0;" +
            "DLNA.ORG_FLAGS=01700000000000000000000000000000"
    }

    /**
     * Rewrite an HLS playlist so segments/keys/sub-playlists are
     * fetched through the relay. [relayBase] is
     * "http://phone:port/s/TOKEN/seg/" and each absolute upstream
     * URL is base64url-appended; the token gates access.
     */
    fun rewritePlaylist(
        playlist: String,
        playlistUrl: String,
        relayBase: String,
    ): String {
        fun proxied(raw: String): String {
            val absolute = runCatching {
                URL(URL(playlistUrl), raw.trim()).toString()
            }.getOrDefault(raw.trim())
            val encoded = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(absolute.toByteArray(Charsets.UTF_8))
            return relayBase + encoded
        }
        return playlist.lineSequence().joinToString("\n") { line ->
            val trimmed = line.trim()
            when {
                trimmed.isEmpty() -> line
                trimmed.startsWith("#") -> {
                    // URI="..." attributes (keys, alternate renditions).
                    Regex("""URI="([^"]+)"""").replace(line) { match ->
                        "URI=\"${proxied(match.groupValues[1])}\""
                    }
                }
                else -> proxied(trimmed)
            }
        }
    }

    fun decodeSegmentUrl(encoded: String): String? = runCatching {
        val decoded = String(
            Base64.getUrlDecoder().decode(encoded), Charsets.UTF_8,
        )
        decoded.takeIf {
            it.startsWith("http://") || it.startsWith("https://")
        }
    }.getOrNull()

    /**
     * Pick the LAN IPv4 the TV should dial: private, non-loopback,
     * Wi-Fi/ethernet preferred, VPN tunnels (tun/ppp) excluded —
     * advertising a VPN address is a classic "TV never connects".
     */
    fun pickLanAddress(
        candidates: List<Pair<String, String>>,
    ): String? {
        val usable = candidates.filter { (iface, ip) ->
            Dlna.isPrivateLanUrl("http://$ip/") &&
                !ip.startsWith("127.") &&
                !iface.startsWith("tun") && !iface.startsWith("ppp") &&
                !iface.startsWith("rmnet") && !iface.startsWith("ccmni")
        }
        return usable.firstOrNull { it.first.startsWith("wlan") }?.second
            ?: usable.firstOrNull { it.first.startsWith("eth") }?.second
            ?: usable.firstOrNull()?.second
    }

    fun humanBytes(bytes: Long): String = when {
        bytes < 0L -> "unknown size"
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "%.0f KB".format(bytes / 1024.0)
        bytes < 1024L * 1024L * 1024L ->
            "%.1f MB".format(bytes / (1024.0 * 1024.0))
        else -> "%.2f GB".format(bytes / (1024.0 * 1024.0 * 1024.0))
    }

    // ---- relay server ----

    private class Upstream(
        val url: String,
        val ext: String,
        val userAgent: String,
        val headers: Map<String, String>,
        val isLive: Boolean,
    )

    private val lock = Any()
    private var serverSocket: ServerSocket? = null
    private var upstream: Upstream? = null
    private var token: String = ""
    private var advertisedHostPort: String = ""
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private val executor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "dlna-relay").apply { isDaemon = true }
    }

    /** One upstream fetch at a time: max-1 accounts reject a
     *  second connection, and the TV's newest request (seek,
     *  probe-then-play) is always the one that matters. */
    private val activeCall = AtomicReference<Call?>(null)
    private val bytesServed = AtomicLong(0L)
    private val tvRequests = AtomicLong(0L)

    @Volatile
    private var probedLength: Long = -1L

    @Volatile
    private var probedType: String = ""

    private val events = CopyOnWriteArrayList<String>()
    private var startedAtMs: Long = 0L

    private fun log(event: String) {
        val at = if (startedAtMs > 0L) {
            "+${(System.currentTimeMillis() - startedAtMs) / 1000}s "
        } else ""
        events.add(at + event)
        while (events.size > 40) events.removeAt(0)
    }

    /** Short human diagnostics, safe to show/share (no URLs). */
    fun diagnostics(): String {
        if (events.isEmpty()) return ""
        val summary = "TV requests: ${tvRequests.get()} · " +
            "relayed: ${humanBytes(bytesServed.get())}"
        return (events.takeLast(8) + summary).joinToString("\n")
    }

    val isRunning: Boolean get() = serverSocket != null

    /** Upstream file size once probed (for DLNA byte seek). */
    val probedTotalBytes: Long get() = probedLength

    /** Device/title of the live cast, for the foreground
     *  service's notification Stop action. */
    @Volatile
    var castDevice: Dlna.Device? = null
        private set

    @Volatile
    var castTitle: String = ""
        private set

    fun attachCast(device: Dlna.Device, title: String) {
        castDevice = device
        castTitle = title
    }

    private val relayClient: OkHttpClient by lazy {
        PlaybackNet.client.newBuilder()
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private fun lanAddress(): String? {
        val candidates = mutableListOf<Pair<String, String>>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addresses = iface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val address = addresses.nextElement()
                    if (address is Inet4Address) {
                        candidates.add(
                            iface.name to (address.hostAddress ?: ""),
                        )
                    }
                }
            }
        }
        return pickLanAddress(candidates)
    }

    /**
     * Start (or restart) the relay for one title and return the
     * LAN URL to hand the TV, or null when no LAN address exists
     * (caller falls back to sending the direct URL).
     */
    fun start(
        context: Context,
        upstreamUrl: String,
        ext: String,
        userAgent: String,
        headers: Map<String, String>,
        isLive: Boolean,
    ): Session? {
        stop()
        val lanIp = lanAddress() ?: return null
        val cleanExt = ext.lowercase().filter { it.isLetterOrDigit() }
            .ifBlank {
                upstreamUrl.substringBefore('?')
                    .substringAfterLast('.', "")
                    .lowercase().filter { it.isLetterOrDigit() }
            }.ifBlank { "mp4" }
        synchronized(lock) {
            upstream = Upstream(
                upstreamUrl, cleanExt, userAgent, headers, isLive,
            )
            token = ByteArray(12).also {
                SecureRandom().nextBytes(it)
            }.joinToString("") { "%02x".format(it) }
            events.clear()
            bytesServed.set(0L)
            tvRequests.set(0L)
            probedLength = -1L
            probedType = ""
            startedAtMs = System.currentTimeMillis()
            val socket = ServerSocket(0)
            serverSocket = socket
            val port = socket.localPort
            advertisedHostPort = "$lanIp:$port"
            log("Relay ready on phone ($lanIp:$port), " +
                "format .$cleanExt${if (isLive) ", live" else ""}")
            executor.execute { acceptLoop(socket) }
            acquireLocks(context)
            return Session(
                "http://$lanIp:$port/s/$token/video.$cleanExt", token,
            )
        }
    }

    fun stop() {
        synchronized(lock) {
            activeCall.getAndSet(null)?.let {
                runCatching { it.cancel() }
            }
            serverSocket?.let { runCatching { it.close() } }
            serverSocket = null
            upstream = null
            castDevice = null
            castTitle = ""
            token = ""
            advertisedHostPort = ""
            releaseLocks()
        }
    }

    private fun acquireLocks(context: Context) {
        runCatching {
            val wifi = context.applicationContext
                .getSystemService(Context.WIFI_SERVICE) as? WifiManager
            wifiLock = wifi?.createWifiLock(
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "streamora-dlna",
            )?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }
        runCatching {
            val power = context.applicationContext
                .getSystemService(Context.POWER_SERVICE) as? PowerManager
            wakeLock = power?.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK, "streamora:dlna-relay",
            )?.apply {
                setReferenceCounted(false)
                acquire(4 * 60 * 60 * 1000L)
            }
        }
    }

    private fun releaseLocks() {
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wifiLock = null
        wakeLock = null
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (!socket.isClosed) {
            val client = runCatching { socket.accept() }.getOrNull()
                ?: break
            executor.execute { handle(client) }
        }
    }

    private fun handle(client: Socket) {
        client.use { socket ->
            runCatching {
                socket.soTimeout = 30_000
                runCatching { socket.tcpNoDelay = true }
                runCatching { socket.sendBufferSize = 1024 * 1024 }
                val remote = socket.inetAddress?.hostAddress.orEmpty()
                if (!Dlna.isPrivateLanUrl("http://$remote/")) {
                    log("Rejected non-LAN client")
                    return
                }
                val input = BufferedInputStream(socket.getInputStream())
                val output = BufferedOutputStream(socket.getOutputStream())
                // Keep-alive loop: Samsung reuses one connection
                // for probe + range requests.
                while (serveOne(input, output, remote)) {
                    // next request on same connection
                }
            }.onFailure {
                log("TV connection ended (${it.javaClass.simpleName})")
            }
        }
    }

    /** Serve one HTTP request; true to keep the connection open. */
    private fun serveOne(
        input: BufferedInputStream,
        output: BufferedOutputStream,
        remote: String,
    ): Boolean {
        val requestLine = readLine(input) ?: return false
        if (requestLine.isBlank()) return false
        val parts = requestLine.split(' ')
        if (parts.size < 2) return false
        val method = parts[0].uppercase()
        val path = parts[1].substringBefore('?')
        val headers = mutableMapOf<String, String>()
        while (true) {
            val line = readLine(input) ?: return false
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon > 0) {
                headers[line.substring(0, colon).trim().lowercase()] =
                    line.substring(colon + 1).trim()
            }
        }
        val up = upstream ?: return false
        val expectedPrefix = "/s/$token/"
        if (!path.startsWith(expectedPrefix)) {
            writeSimple(output, 404, "Not Found")
            return false
        }
        tvRequests.incrementAndGet()
        val rangeHeader = headers["range"]
        log(
            "TV $method ${path.substringAfterLast('/')}" +
                (rangeHeader?.let { " range $it" } ?: "") +
                " from $remote",
        )
        val rest = path.removePrefix(expectedPrefix)
        return if (rest.startsWith("seg/")) {
            val segmentUrl = decodeSegmentUrl(rest.removePrefix("seg/"))
            if (segmentUrl == null) {
                writeSimple(output, 404, "Not Found")
                false
            } else {
                serveUpstream(
                    output, segmentUrl, method, rangeHeader,
                    up, isPlaylistCandidate = true,
                )
            }
        } else {
            serveUpstream(
                output, up.url, method, rangeHeader, up,
                isPlaylistCandidate = up.ext == "m3u8",
            )
        }
    }

    private fun serveUpstream(
        output: BufferedOutputStream,
        url: String,
        method: String,
        rangeHeader: String?,
        up: Upstream,
        isPlaylistCandidate: Boolean,
    ): Boolean {
        val isHead = method == "HEAD"
        // Answer HEAD from the probe cache when we have it: an
        // extra upstream connection can trip max-1 accounts.
        if (isHead && probedLength > 0L && url == up.url) {
            writeHeaders(
                output, 200, "OK", Dlna.mimeFor(url, up.ext),
                probedLength, null, up.isLive,
            )
            output.flush()
            return true
        }
        val requestBuilder = Request.Builder().url(url)
            .header("User-Agent", up.userAgent)
            .header("Accept", "*/*")
        up.headers.forEach { (name, value) ->
            runCatching { requestBuilder.header(name, value) }
        }
        // Forward the TV's range; if the server ignores it we
        // slice locally below. HEAD becomes a 1-byte ranged GET
        // because Xtream servers often 405 real HEADs.
        when {
            isHead -> requestBuilder.header("Range", "bytes=0-0")
            rangeHeader != null ->
                requestBuilder.header("Range", rangeHeader)
        }
        val call = relayClient.newCall(requestBuilder.build())
        activeCall.getAndSet(call)?.let { previous ->
            if (previous !== call) runCatching { previous.cancel() }
        }
        val response = try {
            call.execute()
        } catch (e: Exception) {
            log("Server fetch failed: ${e.javaClass.simpleName}" +
                (e.message?.let { " ($it)" } ?: ""))
            writeSimple(output, 502, "Bad Gateway")
            return false
        }
        response.use { resp ->
            val body = resp.body
            val upstreamType = body?.contentType()?.toString().orEmpty()
            if (url == up.url) {
                if (upstreamType.isNotBlank()) probedType = upstreamType
                val total = totalLengthOf(resp)
                if (total > 0L) probedLength = total
            }
            log(
                "Server answered ${resp.code}" +
                    (upstreamType.takeIf { it.isNotBlank() }
                        ?.let { ", $it" } ?: "") +
                    (probedLength.takeIf { it > 0L && url == up.url }
                        ?.let { ", ${humanBytes(it)}" } ?: ""),
            )
            if (!resp.isSuccessful || body == null) {
                writeSimple(output, 502, "Bad Gateway")
                return false
            }
            val isPlaylist = isPlaylistCandidate &&
                (url.contains(".m3u8", true) ||
                    upstreamType.contains("mpegurl", true))
            if (isPlaylist) {
                val text = body.string()
                val host = "http://$advertisedHostPort"
                val rewritten = rewritePlaylist(
                    text, url, "$host/s/$token/seg/",
                )
                val bytes = rewritten.toByteArray(Charsets.UTF_8)
                writeHeaders(
                    output, 200, "OK", "application/x-mpegURL",
                    bytes.size.toLong(), null, isLive = true,
                )
                if (!isHead) output.write(bytes)
                output.flush()
                return true
            }
            val mime = Dlna.mimeFor(url, up.ext)
            val total = if (url == up.url) probedLength else -1L
            val wanted = parseRange(rangeHeader, total)
            if (wanted != null && wanted.start > wanted.endInclusive) {
                writeSimple(output, 416, "Range Not Satisfiable")
                return true
            }
            val stream = body.byteStream()
            var skip = 0L
            var serveLength = -1L
            var status = 200
            var statusText = "OK"
            var contentRange: String? = null
            when {
                isHead -> {
                    serveLength = 0L
                }
                wanted != null && resp.code == 206 -> {
                    // Server honoured the range.
                    status = 206
                    statusText = "Partial Content"
                    serveLength = body.contentLength()
                    contentRange = resp.header("Content-Range")
                        ?: "bytes ${wanted.start}-${wanted.endInclusive}/$total"
                }
                wanted != null -> {
                    // Server ignored Range and sent the whole
                    // file: slice it here so the TV still gets
                    // a real 206 (Samsung errors without it).
                    status = 206
                    statusText = "Partial Content"
                    skip = wanted.start
                    serveLength = wanted.length
                    contentRange =
                        "bytes ${wanted.start}-${wanted.endInclusive}/$total"
                    log("Server ignored Range; slicing on phone")
                }
                else -> {
                    serveLength = body.contentLength()
                }
            }
            val chunked = !isHead && serveLength < 0L
            writeHeaders(
                output, status, statusText, mime,
                if (isHead) total.coerceAtLeast(0L) else serveLength,
                contentRange, up.isLive,
            )
            if (isHead) {
                output.flush()
                return true
            }
            val served = copyStream(
                stream, output, skip, serveLength, chunked,
            )
            bytesServed.addAndGet(served)
            output.flush()
            log("Sent ${humanBytes(served)} to TV")
            return true
        }
    }

    /** Total file length from Content-Range or Content-Length. */
    private fun totalLengthOf(resp: okhttp3.Response): Long {
        resp.header("Content-Range")?.substringAfterLast('/')
            ?.toLongOrNull()?.let { if (it > 0L) return it }
        val length = resp.body?.contentLength() ?: -1L
        // A 206 without Content-Range only tells the slice size.
        return if (resp.code == 206) -1L else length
    }

    private fun copyStream(
        input: InputStream,
        output: OutputStream,
        skipBytes: Long,
        maxBytes: Long,
        chunked: Boolean = false,
    ): Long {
        var remainingSkip = skipBytes
        val buffer = ByteArray(256 * 1024)
        while (remainingSkip > 0L) {
            val read = input.read(
                buffer, 0,
                minOf(buffer.size.toLong(), remainingSkip).toInt(),
            )
            if (read < 0) return 0L
            remainingSkip -= read
        }
        var served = 0L
        while (maxBytes < 0L || served < maxBytes) {
            val want = if (maxBytes < 0L) buffer.size else {
                minOf(buffer.size.toLong(), maxBytes - served).toInt()
            }
            val read = input.read(buffer, 0, want)
            if (read < 0) break
            if (chunked) {
                output.write(
                    ("%x\r\n".format(read)).toByteArray(
                        Charsets.US_ASCII,
                    ),
                )
                output.write(buffer, 0, read)
                output.write("\r\n".toByteArray(Charsets.US_ASCII))
            } else {
                output.write(buffer, 0, read)
            }
            served += read
            // Flush periodically so the TV starts decoding
            // instead of waiting for a full buffer.
            if (served % (1024 * 1024L) < buffer.size) output.flush()
        }
        if (chunked) {
            output.write("0\r\n\r\n".toByteArray(Charsets.US_ASCII))
        }
        return served
    }

    private fun writeHeaders(
        output: BufferedOutputStream,
        status: Int,
        statusText: String,
        mime: String,
        contentLength: Long,
        contentRange: String?,
        isLive: Boolean,
    ) {
        val head = buildString {
            append("HTTP/1.1 $status $statusText\r\n")
            append("Content-Type: $mime\r\n")
            if (contentLength >= 0L) {
                append("Content-Length: $contentLength\r\n")
            } else {
                append("Transfer-Encoding: chunked\r\n")
            }
            append("Accept-Ranges: bytes\r\n")
            if (contentRange != null) {
                append("Content-Range: $contentRange\r\n")
            }
            append("transferMode.dlna.org: Streaming\r\n")
            append(
                "contentFeatures.dlna.org: " +
                    "${contentFeatures(isLive)}\r\n",
            )
            append("Server: Streamora DLNA Relay\r\n")
            append("Connection: keep-alive\r\n")
            append("\r\n")
        }
        output.write(head.toByteArray(Charsets.US_ASCII))
        output.flush()
    }

    private fun writeSimple(
        output: BufferedOutputStream,
        status: Int,
        statusText: String,
    ) {
        runCatching {
            output.write(
                ("HTTP/1.1 $status $statusText\r\n" +
                    "Content-Length: 0\r\nConnection: close\r\n\r\n")
                    .toByteArray(Charsets.US_ASCII),
            )
            output.flush()
        }
    }

    private fun readLine(input: BufferedInputStream): String? {
        val bytes = mutableListOf<Byte>()
        while (bytes.size < 8192) {
            val next = input.read()
            if (next < 0) {
                return if (bytes.isEmpty()) null
                else String(bytes.toByteArray(), Charsets.US_ASCII)
                    .trimEnd('\r')
            }
            if (next == '\n'.code) {
                return String(bytes.toByteArray(), Charsets.US_ASCII)
                    .trimEnd('\r')
            }
            bytes.add(next.toByte())
        }
        return String(bytes.toByteArray(), Charsets.US_ASCII)
    }

    private fun MutableList<Byte>.toByteArray(): ByteArray =
        ByteArray(size) { this[it] }
}

package com.neo.novastream.player

import android.content.Context
import android.net.wifi.WifiManager
import android.os.PowerManager
import com.neo.novastream.data.ConnectionBudget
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
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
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

    private const val DEFAULT_CAPACITY = 4096
    private const val LIVE_WARM_TRIES = 3
    private const val LIVE_WARM_RETRY_MS = 800L
    private const val LIVE_WARM_BYTES = 256 * 1024
    private const val LIVE_WARM_FRESH_MS = 25_000L
    private const val ID_BYTES = 16
    private const val REGISTRY_INITIAL_CAPACITY = 16
    private const val DIAGNOSTIC_LINES = 14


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

    /** Range against unknown total: start/end as asked
     *  (end = Long.MAX_VALUE for open-ended), null if invalid
     *  or suffix form (needs total). Pure. Audit2 #24. */
    fun parseRangeUnknown(header: String?): ByteRange? {
        if (header.isNullOrBlank()) return null
        val spec = header.trim()
            .removePrefix("bytes=").substringBefore(',').trim()
        val dash = spec.indexOf('-')
        if (dash <= 0) return null
        val start = spec.substring(0, dash).trim()
            .toLongOrNull() ?: return null
        if (start < 0L) return null
        val endPart = spec.substring(dash + 1).trim()
        val end = if (endPart.isEmpty()) {
            Long.MAX_VALUE
        } else {
            endPart.toLongOrNull() ?: return null
        }
        if (end < start) return null
        return ByteRange(start, end)
    }

    /** contentFeatures.dlna.org value matching our protocolInfo.
     *  OP=11 = time seek AND byte seek; OP=01 told Samsung time
     *  seek was off and it rejected REL_TIME Seek (v1.2.97). */
    fun contentFeatures(isLive: Boolean): String {
        // Live matches the DIDL protocolInfo exactly (profile
        // name + OP=01 byte ranges over the finite length);
        // Samsung compares the two and errors on mismatch.
        val pn = if (isLive) "DLNA.ORG_PN=MPEG_TS_HD_NA_ISO;" else ""
        val op = if (isLive) "01" else "11"
        return pn + "DLNA.ORG_OP=$op;DLNA.ORG_CI=0;" +
            "DLNA.ORG_FLAGS=01700000000000000000000000000000"
    }

    /**
     * Byte offset a live TV request maps to in the finite
     * file illusion. No/invalid range = 0; a start at/past
     * the advertised end wraps to 0 (the TV re-requesting
     * after exhausting the length gets the live edge again
     * instead of a 416 that ends the cast). Pure.
     */
    fun liveRangeStart(rangeHeader: String?): Long {
        val spec = rangeHeader?.trim()
            ?.removePrefix("bytes=")?.substringBefore(',')
            ?.trim().orEmpty()
        val start = spec.substringBefore('-').trim()
            .toLongOrNull() ?: return 0L
        return if (start < 0L || start >= Dlna.LIVE_DLNA_LENGTH) {
            0L
        } else {
            start
        }
    }

    /**
     * Opaque segment registry (audit slice 6): playlist entries
     * are rewritten to random IDs and the absolute upstream URL
     * (which can carry the account login) never leaves the
     * phone — previously it was base64url in the playlist, i.e.
     * trivially decodable by the TV. IDs are random per cast
     * session, deduplicated per URL, and bounded: the eldest
     * entries are evicted past [capacity] so a long live cast
     * cannot grow the map without limit. An evicted/unknown ID
     * resolves to null and the relay answers 404; the TV's next
     * playlist refresh re-registers current segments.
     */
    class SegmentRegistry(
        private val capacity: Int = DEFAULT_CAPACITY,
        private val idSupplier: () -> String = {
            ByteArray(ID_BYTES).also { SecureRandom().nextBytes(it) }
                .joinToString("") { "%02x".format(it) }
        },
    ) {
        private val byId =
            LinkedHashMap<String, String>(
                REGISTRY_INITIAL_CAPACITY, 0.75f, true,
            )
        private val byUrl = HashMap<String, String>()

        @Synchronized
        fun register(url: String): String {
            byUrl[url]?.let { existing ->
                if (byId[existing] == url) return existing
                byUrl.remove(url)
            }
            var id = idSupplier()
            while (byId.containsKey(id)) id = idSupplier()
            byId[id] = url
            byUrl[url] = id
            while (byId.size > capacity.coerceAtLeast(1)) {
                val eldest = byId.entries.first()
                byId.remove(eldest.key)
                if (byUrl[eldest.value] == eldest.key) {
                    byUrl.remove(eldest.value)
                }
            }
            return id
        }

        @Synchronized
        fun resolve(id: String): String? = byId[id]

        @Synchronized
        fun clear() {
            byId.clear()
            byUrl.clear()
        }

        val size: Int
            @Synchronized get() = byId.size
    }

    /** Live registry for the current cast session. */
    val segmentRegistry = SegmentRegistry()

    /**
     * Rewrite an HLS playlist so segments/keys/sub-playlists are
     * fetched through the relay. [relayBase] is
     * "http://phone:port/s/TOKEN/seg/" and each upstream URL is
     * registered under an opaque random ID (see
     * [SegmentRegistry]); no absolute or decodable upstream URL
     * is ever handed to the TV.
     */
    fun rewritePlaylist(
        playlist: String,
        playlistUrl: String,
        relayBase: String,
        registry: SegmentRegistry = segmentRegistry,
    ): String {
        fun proxied(raw: String): String {
            val absolute = runCatching {
                URL(URL(playlistUrl), raw.trim()).toString()
            }.getOrDefault(raw.trim())
            return relayBase + registry.register(absolute)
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

    /**
     * Parse an IP literal in every form inet_aton/OkHttp
     * accept (audit #23): dotted quad, short forms
     * (127.1), single decimal/hex integer (2130706433,
     * 0x7f000001), octal parts (0177.0.0.1), trailing dot,
     * and IPv6 incl. ::ffff:a.b.c.d. Returns address bytes
     * (4 or 16), or null when [host] is not an IP literal
     * (i.e. it is a hostname needing DNS). Pure, tested.
     */
    fun parseIpLiteral(host: String): ByteArray? {
        var h = host.trim().lowercase()
        if (h.startsWith("[") && h.endsWith("]")) {
            h = h.substring(1, h.length - 1)
        }
        // IPv6 zone id (fe80::1%25wlan0 / %wlan0).
        val zone = h.indexOf('%')
        if (zone >= 0) {
            if (':' !in h) return null
            h = h.substring(0, zone)
        }
        if (':' in h) {
            // Valid IPv6 literal: getByName parses without DNS.
            val addr = runCatching {
                java.net.InetAddress.getByName(h)
            }.getOrNull() ?: return null
            // Reject anything the parser treated as a name.
            return addr.address.takeIf {
                it.size == 16 || it.size == 4
            }
        }
        if (h.endsWith(".")) h = h.dropLast(1)
        if (h.isEmpty()) return null
        val parts = h.split('.')
        if (parts.size > 4) return null
        val values = LongArray(parts.size)
        for ((index, part) in parts.withIndex()) {
            if (part.isEmpty()) return null
            val value = when {
                part.startsWith("0x") ->
                    part.drop(2).takeIf { it.isNotEmpty() }
                        ?.toLongOrNull(16)
                part.length > 1 && part.startsWith("0") ->
                    part.toLongOrNull(8)
                else -> part.toLongOrNull(10)
            } ?: return null
            if (value < 0L) return null
            values[index] = value
        }
        // inet_aton: leading parts are single bytes, the last
        // part fills the remaining bytes.
        for (i in 0 until values.size - 1) {
            if (values[i] > 255L) return null
        }
        val lastMax = 1L shl (8 * (5 - values.size))
        if (values.last() >= lastMax) return null
        val bytes = ByteArray(4)
        for (i in 0 until values.size - 1) {
            bytes[i] = values[i].toByte()
        }
        var last = values.last()
        for (i in 3 downTo values.size - 1) {
            bytes[i] = (last and 0xFFL).toByte()
            last = last shr 8
        }
        return bytes
    }

    /**
     * True when address [bytes] is loopback/private/link-local/
     * CGNAT/multicast/reserved/documentation — anything that
     * is not a normal public unicast address (audit #23).
     * IPv4-mapped/NAT64 IPv6 unwraps to its IPv4. Pure.
     */
    fun isPrivateOrReservedAddress(bytes: ByteArray): Boolean {
        fun u(index: Int): Int = bytes[index].toInt() and 0xFF
        return when (bytes.size) {
            4 -> when {
                u(0) == 0 || u(0) == 10 || u(0) == 127 -> true
                u(0) == 100 && u(1) in 64..127 -> true
                u(0) == 169 && u(1) == 254 -> true
                u(0) == 172 && u(1) in 16..31 -> true
                u(0) == 192 && u(1) == 0 && u(2) == 0 -> true
                u(0) == 192 && u(1) == 0 && u(2) == 2 -> true
                u(0) == 192 && u(1) == 168 -> true
                u(0) == 198 && u(1) in 18..19 -> true
                u(0) == 198 && u(1) == 51 && u(2) == 100 -> true
                u(0) == 203 && u(1) == 0 && u(2) == 113 -> true
                u(0) >= 224 -> true
                else -> false
            }
            16 -> when {
                // :: and ::1
                bytes.all { it == 0.toByte() } -> true
                bytes.dropLast(1).all { it == 0.toByte() } &&
                    u(15) == 1 -> true
                // ::ffff:a.b.c.d mapped
                bytes.take(10).all { it == 0.toByte() } &&
                    u(10) == 0xFF && u(11) == 0xFF ->
                    isPrivateOrReservedAddress(
                        bytes.copyOfRange(12, 16),
                    )
                // 64:ff9b::/96 NAT64 embeds the IPv4
                u(0) == 0x00 && u(1) == 0x64 && u(2) == 0xFF &&
                    u(3) == 0x9B &&
                    bytes.copyOfRange(4, 12)
                        .all { it == 0.toByte() } ->
                    isPrivateOrReservedAddress(
                        bytes.copyOfRange(12, 16),
                    )
                u(0) == 0x01 && u(1) == 0x00 -> true // 100::/64
                u(0) == 0x20 && u(1) == 0x01 && u(2) == 0x0D &&
                    u(3) == 0xB8 -> true // documentation
                u(0) and 0xFE == 0xFC -> true // fc00::/7 ULA
                u(0) == 0xFE && u(1) and 0xC0 == 0x80 -> true
                u(0) == 0xFF -> true // multicast
                else -> false
            }
            else -> true
        }
    }

    /** Short-TTL DNS cache for the segment allowlist so a
     *  playlist of segments on one CDN host resolves once. */
    private val segmentDnsCache =
        java.util.concurrent.ConcurrentHashMap<
            String, Pair<Long, List<ByteArray>>>()

    private fun resolveHostAddresses(
        host: String,
    ): List<ByteArray> {
        val now = System.currentTimeMillis()
        segmentDnsCache[host]?.let { (atMs, addresses) ->
            if (now - atMs < 60_000L) return addresses
        }
        val addresses = runCatching {
            java.net.InetAddress.getAllByName(host)
                .map { it.address }
        }.getOrDefault(emptyList())
        if (addresses.isNotEmpty()) {
            if (segmentDnsCache.size > 256) {
                segmentDnsCache.clear()
            }
            segmentDnsCache[host] = now to addresses
        }
        return addresses
    }

    /**
     * Segment allowlist (audit sync/security safety + #23):
     * a token holder must not turn the relay into an
     * arbitrary-URL proxy into the LAN. Public CDN segment
     * hosts are allowed (HLS segments legitimately live
     * elsewhere); loopback/private/reserved hosts are allowed
     * only when they ARE the upstream host (local server
     * casting keeps working). Encoded IP forms (2130706433,
     * 0x7f000001, 0177.0.0.1, ::ffff:127.0.0.1) are decoded
     * before judging, and hostnames are RESOLVED and rejected
     * when any answer is private/reserved (DNS rebinding to
     * the LAN). Resolution failure fails closed — the fetch
     * would fail anyway. Honest limit: check-then-connect
     * still races a rebinding resolver with a sub-second TTL;
     * the relay client re-checks every redirect hop too.
     * [resolver] is injectable for tests.
     */
    fun isAllowedSegmentUrl(
        segmentUrl: String,
        upstreamUrl: String,
        resolver: (String) -> List<ByteArray> =
            ::resolveHostAddresses,
    ): Boolean {
        val segment = runCatching { URL(segmentUrl) }.getOrNull()
            ?: return false
        if (segment.protocol != "http" &&
            segment.protocol != "https"
        ) {
            return false
        }
        val host = segment.host.lowercase().trimEnd('.')
        if (host.isBlank()) return false
        val upstreamHost = runCatching { URL(upstreamUrl).host }
            .getOrNull()?.lowercase()?.trimEnd('.').orEmpty()
        if (host == upstreamHost) return true
        // Same upstream reached through an encoded spelling.
        val segmentIp = parseIpLiteral(host)
        val upstreamIp = parseIpLiteral(upstreamHost)
        if (segmentIp != null && upstreamIp != null &&
            segmentIp.contentEquals(upstreamIp)
        ) {
            return true
        }
        if (host == "localhost" || host.endsWith(".localhost") ||
            host.endsWith(".local") ||
            host.endsWith(".internal") ||
            host.endsWith(".home.arpa")
        ) {
            return false
        }
        if (segmentIp != null) {
            return !isPrivateOrReservedAddress(segmentIp)
        }
        // A host that looks like a broken IP literal (all
        // numeric/hex parts) must not fall through to DNS,
        // where a resolver might still interpret it.
        if (host.split('.').all { part ->
                part.isNotEmpty() && part.all { it.isDigit() }
            }
        ) {
            return false
        }
        if ('%' in host) return false
        val addresses = resolver(host)
        if (addresses.isEmpty()) return false
        return addresses.none { isPrivateOrReservedAddress(it) }
    }

    /** Resolve an opaque segment ID; null = unknown/evicted. */
    fun resolveSegmentId(id: String): String? =
        segmentRegistry.resolve(id)?.takeIf {
            it.startsWith("http://") || it.startsWith("https://")
        }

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

    /**
     * LAN address to advertise to one specific TV: an address
     * on the TV's own subnet wins (same band), otherwise the
     * normal Wi-Fi address -- across 2.4GHz/5GHz bands or
     * separate subnets the router routes unicast to that
     * address, which is exactly what remembered-TV casting
     * relies on. Pure, unit-tested both band directions.
     */
    fun pickLanAddressFor(
        tvHost: String,
        candidates: List<Pair<String, String>>,
    ): String? {
        val tvPrefix = tvHost.split('.')
            .take(3).joinToString(".")
        val sameSubnet = candidates.filter {
            tvPrefix.isNotBlank() &&
                it.second.substringBeforeLast('.') == tvPrefix
        }
        return pickLanAddress(sameSubnet)
            ?: pickLanAddress(candidates)
    }

    /** Current phone LAN address for reaching [tvHost]. */
    fun lanAddressFor(tvHost: String): String? =
        pickLanAddressFor(tvHost, lanCandidates())

    private fun lanCandidates(): List<Pair<String, String>> {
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
                            iface.name to
                                (address.hostAddress ?: ""),
                        )
                    }
                }
            }
        }
        return candidates
    }

    fun humanBytes(bytes: Long): String = when {
        bytes < 0L -> "unknown size"
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "%.0f KB".format(bytes / 1024.0)
        bytes < 1024L * 1024L * 1024L ->
            "%.1f MB".format(bytes / (1024.0 * 1024.0))
        else -> "%.2f GB".format(bytes / (1024.0 * 1024.0 * 1024.0))
    }

    // ---- Matroska clip helpers (unit-tested) ----

    /** EBML variable-int length from its first byte (1..8). */
    fun ebmlVintLength(firstByte: Int): Int {
        var mask = 0x80
        var length = 1
        while (length <= 8 && firstByte and mask == 0) {
            mask = mask shr 1
            length++
        }
        return length.coerceAtMost(8)
    }

    /** Offset of the first Matroska Cluster element, or -1. */
    fun findClusterOffset(bytes: ByteArray, from: Int = 0): Int {
        var i = from.coerceAtLeast(0)
        while (i + 4 <= bytes.size) {
            if (bytes[i] == 0x1F.toByte() &&
                bytes[i + 1] == 0x43.toByte() &&
                bytes[i + 2] == 0xB6.toByte() &&
                bytes[i + 3] == 0x75.toByte()
            ) {
                return i
            }
            i++
        }
        return -1
    }

    /**
     * Timestamp (ms) of the cluster at [clusterOffset]: the
     * first child element is Timestamp (0xE7) in TimestampScale
     * units (default 1ms). -1 when unparsable.
     */
    fun parseClusterTimestampMs(
        bytes: ByteArray,
        clusterOffset: Int,
        timestampScaleNs: Long = 1_000_000L,
    ): Long {
        var i = clusterOffset + 4
        if (i >= bytes.size) return -1L
        i += ebmlVintLength(bytes[i].toInt() and 0xFF) // cluster size
        if (i + 2 > bytes.size || bytes[i] != 0xE7.toByte()) return -1L
        i++
        if (i >= bytes.size) return -1L
        val sizeLen = ebmlVintLength(bytes[i].toInt() and 0xFF)
        var size = bytes[i].toInt() and (0xFF shr sizeLen)
        for (k in 1 until sizeLen) {
            if (i + k >= bytes.size) return -1L
            size = (size shl 8) or (bytes[i + k].toInt() and 0xFF)
        }
        i += sizeLen
        if (size <= 0 || size > 8 || i + size > bytes.size) return -1L
        var value = 0L
        for (k in 0 until size) {
            value = (value shl 8) or (bytes[i + k].toInt() and 0xFF).toLong()
        }
        return value * timestampScaleNs / 1_000_000L
    }

    /** TimestampScale (ns) from header bytes; default 1ms. */
    fun parseTimestampScaleNs(header: ByteArray): Long {
        var i = 0
        while (i + 3 <= header.size) {
            if (header[i] == 0x2A.toByte() &&
                header[i + 1] == 0xD7.toByte() &&
                header[i + 2] == 0xB1.toByte()
            ) {
                var j = i + 3
                if (j >= header.size) break
                val sizeLen = ebmlVintLength(header[j].toInt() and 0xFF)
                var size = header[j].toInt() and (0xFF shr sizeLen)
                for (k in 1 until sizeLen) {
                    if (j + k >= header.size) return 1_000_000L
                    size = (size shl 8) or (header[j + k].toInt() and 0xFF)
                }
                j += sizeLen
                if (size in 1..8 && j + size <= header.size) {
                    var value = 0L
                    for (k in 0 until size) {
                        value = (value shl 8) or
                            (header[j + k].toInt() and 0xFF).toLong()
                    }
                    if (value > 0L) return value
                }
                break
            }
            i++
        }
        return 1_000_000L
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
    private val clientSockets =
        java.util.Collections.newSetFromMap(
            java.util.concurrent.ConcurrentHashMap<Socket, Boolean>(),
        )
    private var upstream: Upstream? = null
    private var token: String = ""
    private var advertisedHostPort: String = ""
    /** Connection-budget slot held while the relay serves a
     *  cast (audit slice 4); released on stop. */
    private var castLease: ConnectionBudget.Lease? = null

    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    /**
     * Arabic SRT sidecar bytes (Batch B, opt-in): served to the
     * TV at /s/TOKEN/subtitle.srt and advertised in DIDL
     * CaptionInfoEx + the CaptionInfo.sec response header.
     * In-memory only, cleared on stop/start; empty = no sidecar
     * and relay behaviour is exactly as before.
     */
    @Volatile
    private var subtitleBytes: ByteArray = ByteArray(0)

    /** WebVTT form of the same sidecar (Chromecast receivers
     *  take text/vtt, not SRT). Derived in [setSubtitle]. */
    @Volatile
    private var subtitleVttBytes: ByteArray = ByteArray(0)

    /** Attach (or clear, with null/empty) the SRT sidecar. */
    fun setSubtitle(srtBytes: ByteArray?) {
        subtitleBytes = srtBytes
            ?.takeIf { it.isNotEmpty() && it.size <= 5_000_000 }
            ?: ByteArray(0)
        subtitleVttBytes = if (subtitleBytes.isEmpty()) {
            ByteArray(0)
        } else {
            srtToVtt(
                String(subtitleBytes, Charsets.UTF_8),
            ).toByteArray(Charsets.UTF_8)
        }
        if (subtitleBytes.isNotEmpty()) {
            log("Arabic subtitle sidecar ready (${humanBytes(subtitleBytes.size.toLong())})")
        }
    }

    val hasSubtitle: Boolean get() = subtitleBytes.isNotEmpty()

    /** LAN sidecar URL for DIDL, or "" when none/not running. */
    fun subtitleUrl(): String {
        if (subtitleBytes.isEmpty() ||
            advertisedHostPort.isBlank() || token.isBlank()
        ) {
            return ""
        }
        return "http://$advertisedHostPort/s/$token/subtitle.srt"
    }

    /** LAN WebVTT sidecar URL for Chromecast, or "". */
    fun subtitleVttUrl(): String {
        if (subtitleVttBytes.isEmpty() ||
            advertisedHostPort.isBlank() || token.isBlank()
        ) {
            return ""
        }
        return "http://$advertisedHostPort/s/$token/subtitle.vtt"
    }

    /**
     * SRT -> WebVTT: header plus comma decimal separators in
     * cue timestamps become dots. Cue index lines stay as VTT
     * cue identifiers, which receivers accept. Pure.
     */
    fun srtToVtt(srt: String): String {
        val body = srt.trimStart('\uFEFF')
            .replace("\r\n", "\n")
            .replace(
                Regex(
                    """(\d{2}:\d{2}:\d{2}),(\d{3})""" +
                        """\s*-->\s*""" +
                        """(\d{2}:\d{2}:\d{2}),(\d{3})""",
                ),
                "$1.$2 --> $3.$4",
            )
            .trim()
        return if (body.isEmpty()) {
            ""
        } else {
            buildString {
                appendLine("WEBVTT")
                appendLine()
                appendLine(body)
            }
        }
    }

    /**
     * Bounded relay pool: 1 accept loop + TV connection
     * handlers. The previous unbounded cached pool let a TV
     * (or anything on the LAN that found the port) spawn a
     * thread per connection without limit, each holding a
     * 256 KB copy buffer and an upstream call. SynchronousQueue
     * = direct handoff: handler tasks block for the whole
     * stream, so queueing them behind busy threads would stall
     * the TV's probe/subtitle requests — instead a thread is
     * spawned up to the cap and excess connections are rejected
     * (closed) in acceptLoop. 16 is far above a real TV's
     * parallel connections (probe + stream + subtitle/clip);
     * idle threads die after 60s so nothing lingers between
     * casts.
     */
    private val executor = ThreadPoolExecutor(
        0, 16, 60L, TimeUnit.SECONDS, SynchronousQueue(),
    ) { runnable ->
        Thread(runnable, "dlna-relay").apply { isDaemon = true }
    }

    /** Audit2 #24: TV upstream calls tracked as a set — a new
     *  TV request must not cancel the stream already playing.
     *  Capped; oldest cancelled only beyond the cap. Clip
     *  probes use their own slot and never touch TV streams. */
    private val activeCalls =
        java.util.Collections.newSetFromMap(
            java.util.concurrent.ConcurrentHashMap<Call, Boolean>(),
        )
    private val activeCallOrder =
        java.util.concurrent.ConcurrentLinkedQueue<Call>()
    private val probeCall = AtomicReference<Call?>(null)

    private fun registerActive(call: Call) {
        activeCalls.add(call)
        activeCallOrder.add(call)
        while (activeCalls.size > 4) {
            val oldest = activeCallOrder.poll() ?: break
            if (activeCalls.remove(oldest) && oldest !== call) {
                runCatching { oldest.cancel() }
            }
        }
    }

    private fun cancelAllActive() {
        probeCall.getAndSet(null)?.let {
            runCatching { it.cancel() }
        }
        activeCalls.forEach { runCatching { it.cancel() } }
        activeCalls.clear()
        activeCallOrder.clear()
    }

    /**
     * Single-claim ownership store (audit2 #1): exactly one
     * consumer can claim the stored value; storing a new one
     * or discarding closes the displaced value, and a claimed
     * value is never closed by the store — its claimer owns
     * it. The old plain @Volatile var let two TV GETs share
     * one warmed response (and warmLive closed the response
     * it had just stored, so the TV was served a closed body:
     * the first-try DLNA live failure).
     */
    class SingleClaimStore<T : java.io.Closeable> {
        private val ref = AtomicReference<T?>(null)

        /** Store [value], closing any displaced previous. */
        fun store(value: T) {
            ref.getAndSet(value)?.let {
                runCatching { it.close() }
            }
        }

        /** Atomically take ownership; null when empty/already
         *  claimed. The caller must close the claimed value. */
        fun claim(): T? = ref.getAndSet(null)

        /** Drop and close any stored value. */
        fun discard() {
            claim()?.let { runCatching { it.close() } }
        }

        val hasValue: Boolean get() = ref.get() != null
    }

    /** Pre-warmed live upstream (v1.2.244): opened BEFORE the
     *  TV is told to play, first bytes already buffered, so the
     *  TV's GET is answered instantly instead of racing a cold
     *  fetch against the max-1 slot the phone player just freed
     *  (Mohammed: first try TV error, second try worked). */
    private class WarmedLive(
        val response: okhttp3.Response,
        val prefix: ByteArray,
        val atMs: Long,
    ) : java.io.Closeable {
        override fun close() {
            runCatching { response.close() }
        }
    }

    private val warmedLiveStore = SingleClaimStore<WarmedLive>()

    private fun discardWarmedLive() {
        warmedLiveStore.discard()
    }

    /**
     * Open the live upstream now and buffer its first bytes.
     * Blocking (retries while the max-1 slot frees); call off
     * the main thread before SetAVTransportURI. Returns true
     * when bytes are flowing and held ready for the TV.
     */
    fun warmLive(): Boolean {
        val up = upstream
        var warmed = false
        if (up == null || !up.isLive) return false
        discardWarmedLive()
        repeat(LIVE_WARM_TRIES) { attempt ->
            if (warmed) return@repeat
            val response = runCatching {
                liveUpstreamCall(up).execute()
            }.getOrNull()
            val body = response?.body
            if (response != null && response.isSuccessful &&
                body != null
            ) {
                val prefix = runCatching {
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(64 * 1024)
                    val input = body.byteStream()
                    while (out.size() < LIVE_WARM_BYTES) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                    }
                    out.toByteArray()
                }.getOrDefault(ByteArray(0))
                if (prefix.isNotEmpty()) {
                    // Ownership passes to the store: the
                    // response must stay OPEN so serveWarmedLive
                    // can copy past the buffered prefix. Closing
                    // it here (the old code) handed the TV a
                    // closed body — first-try live failure
                    // (audit2 #1). Only an unstored response
                    // (empty prefix) is closed below.
                    warmedLiveStore.store(
                        WarmedLive(
                            response, prefix,
                            System.currentTimeMillis(),
                        ),
                    )
                    log(
                        "Live pre-warmed " +
                            humanBytes(prefix.size.toLong()) +
                            " ready for TV",
                    )
                    warmed = true
                } else {
                    runCatching { response.close() }
                }
            } else {
                log(
                    "Live warm attempt ${attempt + 1} " +
                        "answered ${response?.code ?: "no reply"}",
                )
                runCatching { response?.close() }
            }
            if (!warmed && attempt < LIVE_WARM_TRIES - 1) {
                Thread.sleep(LIVE_WARM_RETRY_MS)
            }
        }
        return warmed
    }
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
        return (events.takeLast(DIAGNOSTIC_LINES) + summary).joinToString("\n")
    }

    val isRunning: Boolean get() = serverSocket != null

    /** Bytes relayed to the TV this session (live proof). */
    fun bytesServedTotal(): Long = bytesServed.get()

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

    /**
     * Cast lifecycle (v1.2.98). Exactly one playback owner:
     * IDLE = phone, STARTING/LIVE = TV, STOPPING = ending.
     * Before this, quitting the cast ON the TV was never
     * detected: castDevice stayed set forever, so replaying
     * the title re-adopted the dead cast for the controls
     * while the phone player also autoplayed — both playing
     * unsynced, phone controls routed to the dead TV session.
     */
    enum class CastState { IDLE, STARTING, LIVE, STOPPING }

    const val STARTING_TIMEOUT_MS = 90_000L

    @Volatile
    var castState: CastState = CastState.IDLE
        private set

    @Volatile
    var castStartedAtMs: Long = 0L
        private set

    @Volatile
    var lastSeekAtMs: Long = 0L
        private set

    /** Where the last cast ended (preserved across stop()). */
    @Volatile
    var endedTitle: String = ""
        private set

    @Volatile
    var endedPositionMs: Long = 0L
        private set

    @Volatile
    var endedDurationMs: Long = 0L
        private set

    fun markCastLive() {
        if (castDevice != null &&
            castState == CastState.STARTING
        ) {
            castState = CastState.LIVE
        }
    }

    /**
     * A cast stuck in STARTING (TV never confirmed, process
     * died mid-send, service poll unreachable) must not own
     * playback forever: after [STARTING_TIMEOUT_MS] it is
     * cleaned up and the phone owns playback again.
     */
    fun isStuckStarting(
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean =
        castState == CastState.STARTING &&
            castStartedAtMs > 0L &&
            nowMs - castStartedAtMs > STARTING_TIMEOUT_MS

    fun markCastStopping() {
        if (castState != CastState.IDLE) {
            castState = CastState.STOPPING
        }
    }

    fun noteSeekActivity() {
        lastSeekAtMs = System.currentTimeMillis()
    }

    /** TV transport states that mean "nothing is playing". */
    fun isTerminalTransport(state: String): Boolean =
        state == "STOPPED" || state == "NO_MEDIA_PRESENT"

    fun isLiveTransport(state: String): Boolean =
        state == "PLAYING" || state == "PAUSED_PLAYBACK" ||
            state == "TRANSITIONING"

    /**
     * True when the TV itself ended the cast (user quit on
     * the TV / title finished). Requires a LIVE cast, two
     * consecutive terminal polls, and guards so a starting
     * cast or a seek/clip-restart (TV briefly STOPPED while
     * it rebuffers) is never mistaken for a quit.
     */
    fun externalStopConfirmed(
        state: String,
        consecutiveTerminalPolls: Int,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean =
        castState == CastState.LIVE &&
            isTerminalTransport(state) &&
            consecutiveTerminalPolls >= 2 &&
            nowMs - castStartedAtMs > 15_000L &&
            nowMs - lastSeekAtMs > 12_000L

    /** Cast parameters kept for auto-reconnect/resume. */
    @Volatile
    var castExt: String = ""
        private set

    @Volatile
    var castPosterUrl: String = ""
        private set

    @Volatile
    var castIsLive: Boolean = false
        private set

    fun attachCast(
        device: Dlna.Device,
        title: String,
        durationMs: Long = 0L,
        ext: String = "",
        posterUrl: String = "",
        isLive: Boolean = false,
    ) {
        castDevice = device
        castTitle = title
        castExt = ext
        castPosterUrl = posterUrl
        castIsLive = isLive
        castState = CastState.STARTING
        castStartedAtMs = System.currentTimeMillis()
        lastSeekAtMs = 0L
        endedTitle = ""
        endedPositionMs = 0L
        endedDurationMs = 0L
        if (durationMs > 0L) castDurationMs = durationMs
    }

    /** Whole-title duration of the live cast (0 = unknown). */
    @Volatile
    var castDurationMs: Long = 0L
        private set

    /**
     * Persists cast progress (positionMs, durationMs). Set by
     * the player screen; DlnaCastService polls the TV and calls
     * this even while the app is minimized / the player screen
     * is gone, so quitting and replaying resumes exactly where
     * the TV left off instead of the stale pre-cast spot.
     */
    @Volatile
    var progressSaver: ((Long, Long) -> Unit)? = null

    /** Last effective TV position/duration (whole-title terms). */
    @Volatile
    var lastPositionMs: Long = 0L

    @Volatile
    var lastDurationMs: Long = 0L

    // ---- relay clip (seek-by-restart) state ----
    // When the TV refuses every SOAP seek dialect, playback
    // restarts from a virtual stream that begins at the target
    // byte offset: MKV header bytes + file bytes from the
    // offset. clipStartMs is added back to TV-reported time.
    @Volatile
    var clipStartMs: Long = 0L
        private set

    @Volatile
    private var clipByteOffset: Long = 0L

    @Volatile
    private var clipHeader: ByteArray = ByteArray(0)

    @Volatile
    private var clipGeneration: Int = 0

    private var cachedHeader: ByteArray? = null
    private var cachedHeaderForUrl: String = ""

    val clipRemainingBytes: Long
        get() = if (clipStartMs > 0L && probedLength > 0L) {
            clipHeader.size + (probedLength - clipByteOffset)
        } else 0L

    fun noteSeek(event: String) {
        noteSeekActivity()
        log(event)
    }

    /** Diagnostics event (reconnect, network change…), bounded log. */
    fun noteEvent(event: String) = log(event)

    /**
     * After a Wi-Fi reconnect the phone may have a new LAN IP,
     * so the URL the TV holds is dead. Rebind the relay on the
     * current LAN address (same token) and report whether the
     * advertised address changed, so the caller can re-send
     * playback to the TV at the exact saved position.
     * Blocking socket work — call off the main thread.
     */
    fun refreshLanAddress(): Boolean {
        if (serverSocket == null || upstream == null) return false
        val lanIp = lanAddress() ?: return false
        synchronized(lock) {
            val currentIp = advertisedHostPort.substringBefore(':')
            if (currentIp == lanIp) return false
            serverSocket?.let { runCatching { it.close() } }
            clientSockets.forEach { runCatching { it.close() } }
            clientSockets.clear()
            val socket = ServerSocket(
                0, 50, java.net.InetAddress.getByName(lanIp),
            )
            serverSocket = socket
            advertisedHostPort = "$lanIp:${socket.localPort}"
            log("Network changed: relay moved to $advertisedHostPort")
            submitAcceptLoop(socket)
            return true
        }
    }

    /** Full-stream relay URL (no clip), or "" when not running. */
    fun fullUrl(): String {
        val up = upstream ?: return ""
        if (advertisedHostPort.isBlank() || token.isBlank()) return ""
        return "http://$advertisedHostPort/s/$token/video.${up.ext}"
    }

    fun clearClip() {
        clipStartMs = 0L
        clipByteOffset = 0L
        clipHeader = ByteArray(0)
    }

    /**
     * Map TV-reported position/duration to whole-title terms.
     * In clip mode most TVs report time within the clip; MKV
     * cluster timestamps can make some report absolute time —
     * told apart by whether the reported duration matches the
     * full title or the remaining clip.
     */
    fun mapTvPosition(tvPosMs: Long, tvDurMs: Long): Pair<Long, Long> {
        val full = castDurationMs
        if (clipStartMs <= 0L) {
            return tvPosMs to maxOf(tvDurMs, full)
        }
        val remaining = (full - clipStartMs).coerceAtLeast(0L)
        val absolute = full > 0L && tvDurMs > 0L &&
            clipStartMs > 15_000L &&
            kotlin.math.abs(tvDurMs - full) <
            kotlin.math.abs(tvDurMs - remaining)
        return if (absolute) {
            tvPosMs to maxOf(tvDurMs, full)
        } else {
            (clipStartMs + tvPosMs) to
                maxOf(full, clipStartMs + tvDurMs)
        }
    }

    private val relayClient: OkHttpClient by lazy {
        PlaybackNet.client.newBuilder()
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            // SSRF guard on EVERY hop (audit #23): the segment
            // allowlist checks the first URL, but a public
            // segment/upstream redirecting to 192.168.x.x would
            // otherwise turn the phone into a LAN proxy. Each
            // relay request is tagged with its upstream URL;
            // a hop is allowed only under the same rule as a
            // segment (public, or the upstream host itself).
            .addNetworkInterceptor { chain ->
                val request = chain.request()
                val upstreamUrl =
                    request.tag(String::class.java)
                if (upstreamUrl != null &&
                    !isAllowedSegmentUrl(
                        request.url.toString(), upstreamUrl,
                    )
                ) {
                    throw java.io.IOException(
                        "relay blocked off-LAN redirect",
                    )
                }
                chain.proceed(request)
            }
            .build()
    }

    private fun lanAddress(tvHost: String = ""): String? =
        if (tvHost.isBlank()) {
            pickLanAddress(lanCandidates())
        } else {
            pickLanAddressFor(tvHost, lanCandidates())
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
        tvHost: String = "",
    ): Session? {
        // Audit2 #24: check LAN first — a failed check must
        // not kill a working cast.
        val lanIp = lanAddress(tvHost) ?: return null
        stop()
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
            clearClip()
            clipGeneration = 0
            cachedHeader = null
            cachedHeaderForUrl = ""
            subtitleBytes = ByteArray(0)
            subtitleVttBytes = ByteArray(0)
            segmentRegistry.clear()
            castDurationMs = 0L
            progressSaver = null
            lastPositionMs = 0L
            lastDurationMs = 0L
            startedAtMs = System.currentTimeMillis()
            val socket = ServerSocket(
                0, 50, java.net.InetAddress.getByName(lanIp),
            )
            serverSocket = socket
            val port = socket.localPort
            advertisedHostPort = "$lanIp:$port"
            log("Relay ready on phone ($lanIp:$port), " +
                "format .$cleanExt${if (isLive) ", live" else ""}")
            submitAcceptLoop(socket)
            acquireLocks(context)
            castLease?.close()
            castLease = ConnectionBudget.acquire(
                ConnectionBudget.Use.CAST,
            )
            return Session(
                "http://$lanIp:$port/s/$token/video.$cleanExt", token,
            )
        }
    }

    fun stop(preserveEnded: Boolean = false) {
        synchronized(lock) {
            if (preserveEnded && castTitle.isNotBlank()) {
                endedTitle = castTitle
                endedPositionMs = lastPositionMs
                endedDurationMs =
                    lastDurationMs.coerceAtLeast(castDurationMs)
            }
            castState = CastState.IDLE
            castStartedAtMs = 0L
            lastSeekAtMs = 0L
            discardWarmedLive()
            cancelAllActive()
            serverSocket?.let { runCatching { it.close() } }
            clientSockets.forEach { runCatching { it.close() } }
            clientSockets.clear()
            serverSocket = null
            upstream = null
            castDevice = null
            castTitle = ""
            castDurationMs = 0L
            progressSaver = null
            lastPositionMs = 0L
            lastDurationMs = 0L
            clearClip()
            cachedHeader = null
            cachedHeaderForUrl = ""
            subtitleBytes = ByteArray(0)
            subtitleVttBytes = ByteArray(0)
            segmentRegistry.clear()
            castLease?.close()
            castLease = null
            token = ""
            advertisedHostPort = ""
            releaseLocks()
        }
    }


    /**
     * Prepare a seek clip starting at [targetMs] and return its
     * LAN URL, or null when a clip is impossible (live, HLS,
     * unknown size/duration). Blocking — call off the main
     * thread. For MKV the file header (everything before the
     * first cluster: EBML/SeekHead/Info/Tracks) is preserved in
     * front of the offset body, the offset is aligned to the
     * next cluster, and the cluster's own timestamp becomes the
     * exact clip start. TS is aligned to a sync byte.
     */
    fun prepareClip(targetMs: Long, durationMs: Long): String? {
        val up = upstream ?: return null
        if (up.isLive || up.ext == "m3u8") return null
        if (durationMs <= 0L || probedLength <= 0L) return null
        if (targetMs <= 1_000L) {
            clearClip()
            return fullUrl().ifBlank { null }
        }
        val total = probedLength
        var byteOffset = Dlna.byteOffsetFor(targetMs, durationMs, total)
        if (byteOffset < 0L) return null
        var header = ByteArray(0)
        var exactStartMs = targetMs
        if (up.ext == "mkv" || up.ext == "webm") {
            header = mkvHeader(up)
            // Align to the next cluster so the TV demuxer starts
            // on a clean boundary, and read its true timestamp.
            val probe = fetchRange(up, byteOffset, byteOffset + 2_097_151L)
            if (probe != null) {
                val clusterAt = findClusterOffset(probe)
                if (clusterAt >= 0) {
                    byteOffset += clusterAt
                    val ts = parseClusterTimestampMs(
                        probe, clusterAt,
                        parseTimestampScaleNs(header),
                    )
                    if (ts in 1 until durationMs) exactStartMs = ts
                }
            }
        } else if (up.ext == "ts") {
            val probe = fetchRange(up, byteOffset, byteOffset + 65_535L)
            if (probe != null) {
                val sync = probe.indexOfFirst { it == 0x47.toByte() }
                if (sync > 0) byteOffset += sync
            }
        }
        if (byteOffset >= total) return null
        synchronized(lock) {
            clipByteOffset = byteOffset
            clipHeader = header
            clipStartMs = exactStartMs
            clipGeneration++
            if (durationMs > 0L) castDurationMs = durationMs
            log(
                "Clip ready at ${Dlna.formatSeekTime(exactStartMs)} " +
                    "(byte ${humanBytes(byteOffset)} of " +
                    "${humanBytes(total)}, header ${header.size} B)",
            )
            return "http://$advertisedHostPort/s/$token/" +
                "clip$clipGeneration/video.${up.ext}"
        }
    }

    /** MKV header bytes (before first cluster), cached per title. */
    private fun mkvHeader(up: Upstream): ByteArray {
        if (cachedHeaderForUrl == up.url) {
            cachedHeader?.let { return it }
        }
        val head = fetchRange(up, 0L, 4_194_303L) ?: return ByteArray(0)
        val clusterAt = findClusterOffset(head)
        val header = if (clusterAt in 1..2_097_152) {
            head.copyOf(clusterAt)
        } else ByteArray(0)
        cachedHeader = header
        cachedHeaderForUrl = up.url
        return header
    }

    /**
     * Fetch an upstream byte range into memory (probe/header).
     * Returns null unless the server honoured the range with
     * 206 (or the range starts at 0, where 200 is fine) — a
     * 200 for a mid-file range would hand back the file start
     * and silently corrupt clip alignment.
     */
    private fun fetchRange(
        up: Upstream,
        start: Long,
        endInclusive: Long,
    ): ByteArray? {
        val requestBuilder = Request.Builder().url(up.url).tag(up.url)
            .header("User-Agent", up.userAgent)
            .header("Accept", "*/*")
            .header("Range", "bytes=$start-$endInclusive")
        up.headers.forEach { (name, value) ->
            runCatching { requestBuilder.header(name, value) }
        }
        val call = relayClient.newCall(requestBuilder.build())
        probeCall.getAndSet(call)?.let { previous ->
            if (previous !== call) runCatching { previous.cancel() }
        }
        return runCatching {
            call.execute().use { resp ->
                val total = totalLengthOf(resp)
                if (total > 0L) probedLength = total
                if (!resp.isSuccessful) return@use null
                if (start > 0L && resp.code != 206) return@use null
                if (resp.code == 206) {
                    val rangeStart = resp.header("Content-Range")
                        ?.substringAfter("bytes ", "")
                        ?.substringBefore('-')?.trim()
                        ?.toLongOrNull()
                    if (rangeStart != null && rangeStart != start) {
                        return@use null
                    }
                }
                val body = resp.body ?: return@use null
                val cap = (endInclusive - start + 1)
                    .coerceIn(1L, 8_388_608L).toInt()
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(64 * 1024)
                val stream = body.byteStream()
                while (out.size() < cap) {
                    val read = stream.read(
                        buffer, 0, minOf(buffer.size, cap - out.size()),
                    )
                    if (read < 0) break
                    out.write(buffer, 0, read)
                }
                out.toByteArray().takeIf { it.isNotEmpty() }
            }
        }.getOrNull()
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

    /**
     * Run [acceptLoop] for [socket] on the bounded pool. If
     * stale handlers from a just-stopped cast still occupy
     * every thread, fall back to one dedicated daemon thread
     * rather than a relay that never accepts: start() /
     * refreshLanAddress() close the previous server socket
     * first, so at most one such accept thread is live per
     * session and it exits when its socket closes.
     */
    private fun submitAcceptLoop(socket: ServerSocket) {
        try {
            executor.execute { acceptLoop(socket) }
        } catch (e: RejectedExecutionException) {
            Thread({ acceptLoop(socket) }, "dlna-relay-accept")
                .apply { isDaemon = true }
                .start()
        }
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (!socket.isClosed) {
            val client = runCatching { socket.accept() }.getOrNull()
                ?: break
            clientSockets += client
            try {
                executor.execute { handle(client) }
            } catch (e: RejectedExecutionException) {
                // Pool saturated (excess/stale connections):
                // close this one and keep accepting — an
                // uncaught rejection here would kill the accept
                // loop and silently end the cast.
                log("Relay busy; rejected extra TV connection")
                clientSockets -= client
                runCatching { client.close() }
            }
        }
    }

    private fun handle(client: Socket) {
        try {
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
        } finally {
            clientSockets -= client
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
        var headerCount = 0
        while (true) {
            val line = readLine(input) ?: return false
            if (line.isEmpty()) break
            if (++headerCount > 64) return false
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
                (if (headers.containsKey("getcontentfeatures.dlna.org")) {
                    " getFeatures"
                } else "") +
                (headers["transfermode.dlna.org"]
                    ?.let { " mode=$it" } ?: "") +
                " from $remote",
        )
        val rest = path.removePrefix(expectedPrefix)
        return if (rest == "subtitle.srt") {
            serveSubtitle(
                output, method, rangeHeader,
                subtitleBytes, "text/srt; charset=utf-8",
            )
        } else if (rest == "subtitle.vtt") {
            serveSubtitle(
                output, method, rangeHeader,
                subtitleVttBytes, "text/vtt; charset=utf-8",
            )
        } else if (rest.startsWith("clip")) {
            serveClip(output, method, rangeHeader, up)
        } else if (rest.startsWith("seg/")) {
            val segmentUrl = resolveSegmentId(rest.removePrefix("seg/"))
            if (segmentUrl == null ||
                !isAllowedSegmentUrl(segmentUrl, up.url)
            ) {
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


    /**
     * Serve the Arabic SRT sidecar. Samsung fetches it after the
     * CaptionInfoEx hint / CaptionInfo.sec header; HEAD and byte
     * ranges are answered properly so its probe succeeds.
     */
    private fun serveSubtitle(
        output: BufferedOutputStream,
        method: String,
        rangeHeader: String?,
        bytes: ByteArray,
        contentType: String,
    ): Boolean {
        if (bytes.isEmpty()) {
            writeSimple(output, 404, "Not Found")
            return false
        }
        val total = bytes.size.toLong()
        val wanted = parseRange(rangeHeader, total)
        if (wanted != null && wanted.start > wanted.endInclusive) {
            writeSimple(output, 416, "Range Not Satisfiable")
            return true
        }
        val start = wanted?.start ?: 0L
        val end = wanted?.endInclusive ?: (total - 1L)
        val length = end - start + 1L
        val head = buildString {
            append(
                "HTTP/1.1 ${if (wanted != null) 206 else 200} " +
                    "${if (wanted != null) "Partial Content" else "OK"}\r\n",
            )
            append("Content-Type: $contentType\r\n")
            append("Content-Length: $length\r\n")
            append("Accept-Ranges: bytes\r\n")
            if (wanted != null) {
                append("Content-Range: bytes $start-$end/$total\r\n")
            }
            append("transferMode.dlna.org: Streaming\r\n")
            append("Server: Streamora DLNA Relay\r\n")
            append("Connection: keep-alive\r\n")
            append("\r\n")
        }
        output.write(head.toByteArray(Charsets.US_ASCII))
        if (method != "HEAD") {
            output.write(bytes, start.toInt(), length.toInt())
            log("Sent Arabic subtitles to TV (${humanBytes(length)})")
        }
        output.flush()
        return true
    }

    /**
     * Serve the seek clip: virtual file = [MKV header] +
     * upstream bytes from clipByteOffset. TV range requests map
     * piecewise onto header bytes / upstream ranges, with real
     * 206 + Content-Range in virtual-file terms.
     */
    private fun serveClip(
        output: BufferedOutputStream,
        method: String,
        rangeHeader: String?,
        up: Upstream,
    ): Boolean {
        val isHead = method == "HEAD"
        val total = probedLength
        val header = clipHeader
        val base = clipByteOffset
        if (total <= 0L || base >= total || clipStartMs <= 0L) {
            writeSimple(output, 404, "Not Found")
            return false
        }
        val virtualLength = header.size + (total - base)
        val wanted = parseRange(rangeHeader, virtualLength)
        if (wanted != null && wanted.start > wanted.endInclusive) {
            writeSimple(output, 416, "Range Not Satisfiable")
            return true
        }
        val start = wanted?.start ?: 0L
        val end = wanted?.endInclusive ?: (virtualLength - 1)
        val mime = Dlna.mimeFor(up.url, up.ext)
        if (isHead) {
            writeHeaders(
                output, 200, "OK", mime, virtualLength, null, false,
            )
            output.flush()
            return true
        }
        val status = if (wanted != null) 206 else 200
        writeHeaders(
            output, status,
            if (wanted != null) "Partial Content" else "OK",
            mime, end - start + 1,
            if (wanted != null) {
                "bytes $start-$end/$virtualLength"
            } else null,
            isLive = false,
        )
        var served = 0L
        var cursor = start
        // Header piece.
        if (cursor < header.size) {
            val pieceEnd = minOf(end, header.size - 1L)
            val piece = (pieceEnd - cursor + 1).toInt()
            output.write(header, cursor.toInt(), piece)
            served += piece
            cursor = pieceEnd + 1
        }
        // Upstream piece.
        if (cursor <= end) {
            val upstreamStart = base + (cursor - header.size)
            val upstreamEnd = base + (end - header.size)
            val pieceLength = upstreamEnd - upstreamStart + 1
            val requestBuilder = Request.Builder().url(up.url).tag(up.url)
                .header("User-Agent", up.userAgent)
                .header("Accept", "*/*")
                .header(
                    "Range", "bytes=$upstreamStart-$upstreamEnd",
                )
            up.headers.forEach { (name, value) ->
                runCatching { requestBuilder.header(name, value) }
            }
            val call = relayClient.newCall(requestBuilder.build())
            registerActive(call)
            val response = try {
                call.execute()
            } catch (e: Exception) {
                log("Clip fetch failed: ${e.javaClass.simpleName}")
                return false
            }
            response.use { resp ->
                val body = resp.body
                if (!resp.isSuccessful || body == null) {
                    log("Clip fetch answered ${resp.code}")
                    return false
                }
                val skip = if (resp.code == 206) 0L else upstreamStart
                if (skip > 0L) log("Server ignored Range; slicing clip")
                served += copyStream(
                    body.byteStream(), output, skip, pieceLength,
                )
            }
        }
        bytesServed.addAndGet(served)
        output.flush()
        log("Sent clip ${humanBytes(served)} to TV")
        return true
    }

    /**
     * Live TS serving (v1.2.243): finite file illusion.
     * HEAD answers the advertised length WITHOUT touching
     * upstream (Samsung HEADs first; Content-Length: 0 read
     * as an empty stream and errored, and the probe fetch
     * also burned the max-1 connection). GET never forwards
     * the TV's Range upstream and never answers chunked —
     * raw TS with a real Content-Length, connection close.
     */
    private fun serveLiveHead(
        output: BufferedOutputStream, up: Upstream,
    ): Boolean {
        writeHeaders(
            output, 200, "OK", Dlna.mimeFor(up.url, up.ext),
            Dlna.LIVE_DLNA_LENGTH, null, isLive = true,
        )
        output.flush()
        log(
            "Live HEAD answered length " +
                humanBytes(Dlna.LIVE_DLNA_LENGTH),
        )
        return true
    }

    private fun liveUpstreamCall(up: Upstream): Call {
        val requestBuilder = Request.Builder().url(up.url).tag(up.url)
            .header("User-Agent", up.userAgent)
            .header("Accept", "*/*")
        up.headers.forEach { (name, value) ->
            runCatching { requestBuilder.header(name, value) }
        }
        val call = relayClient.newCall(requestBuilder.build())
        registerActive(call)
        return call
    }

    private fun serveWarmedLive(
        output: BufferedOutputStream,
        rangeHeader: String?,
        up: Upstream,
        warmed: WarmedLive,
    ) {
        val total = Dlna.LIVE_DLNA_LENGTH
        val start = liveRangeStart(rangeHeader)
        warmed.response.use { resp ->
            val length = total - start
            val ranged = rangeHeader != null
            writeHeaders(
                output,
                if (ranged) 206 else 200,
                if (ranged) "Partial Content" else "OK",
                Dlna.mimeFor(up.url, up.ext), length,
                if (ranged) {
                    "bytes $start-${total - 1}/$total"
                } else null,
                isLive = true,
                connectionClose = true,
            )
            output.write(warmed.prefix)
            output.flush()
            val served = warmed.prefix.size + copyStream(
                resp.body!!.byteStream(), output, 0L,
                length - warmed.prefix.size,
                flushEach = true,
            )
            bytesServed.addAndGet(served)
            output.flush()
            log("Sent live ${humanBytes(served)} to TV (warmed)")
        }
    }

    /** Cold fetch with transparent retry (max-1 slot freeing). */
    private fun fetchLiveWithRetry(
        up: Upstream,
    ): okhttp3.Response? {
        var response: okhttp3.Response? = null
        repeat(LIVE_WARM_TRIES) { attempt ->
            if (response != null) return@repeat
            val candidate = runCatching {
                liveUpstreamCall(up).execute()
            }.onFailure { e ->
                log(
                    "Live server fetch failed: " +
                        e.javaClass.simpleName +
                        (e.message?.let { " ($it)" } ?: ""),
                )
            }.getOrNull()
            if (candidate != null && candidate.isSuccessful) {
                response = candidate
            } else {
                log(
                    "Live fetch attempt ${attempt + 1} " +
                        "answered ${candidate?.code ?: "no reply"}",
                )
                runCatching { candidate?.close() }
                if (attempt < LIVE_WARM_TRIES - 1) {
                    Thread.sleep(LIVE_WARM_RETRY_MS)
                }
            }
        }
        return response
    }

    private fun serveLive(
        output: BufferedOutputStream,
        method: String,
        rangeHeader: String?,
        up: Upstream,
    ): Boolean {
        var keepAlive = false
        if (method == "HEAD") {
            serveLiveHead(output, up)
            keepAlive = true
        } else {
        val total = Dlna.LIVE_DLNA_LENGTH
        val start = liveRangeStart(rangeHeader)
        // Pre-warmed stream first: instant first byte for TV.
        // Atomic claim (audit2 #1): two TV GETs can never
        // share the one warmed response; the loser cold-fetches.
        val claimed = warmedLiveStore.claim()
        val warmed = claimed?.takeIf {
            System.currentTimeMillis() - it.atMs <
                LIVE_WARM_FRESH_MS
        }
        if (warmed != null) {
            serveWarmedLive(output, rangeHeader, up, warmed)
            return keepAlive
        }
        // Stale claim: we own it, close it before cold fetch
        // (its socket still holds the max-1 slot).
        claimed?.let { runCatching { it.close() } }
        val response = fetchLiveWithRetry(up)
        if (response == null) {
            writeSimple(output, 502, "Bad Gateway")
        }
        response?.use { resp ->
            val body = resp.body
            val upstreamType =
                body?.contentType()?.toString().orEmpty()
            log(
                "Live server answered ${resp.code}" +
                    (upstreamType.takeIf { it.isNotBlank() }
                        ?.let { ", $it" } ?: ""),
            )
            if (!resp.isSuccessful || body == null) {
                writeSimple(output, 502, "Bad Gateway")
            } else {
                val length = total - start
                val ranged = rangeHeader != null
                writeHeaders(
                    output,
                    if (ranged) 206 else 200,
                    if (ranged) "Partial Content" else "OK",
                    Dlna.mimeFor(up.url, up.ext), length,
                    if (ranged) {
                        "bytes $start-${total - 1}/$total"
                    } else null,
                    isLive = true,
                    connectionClose = true,
                )
                val served = copyStream(
                    body.byteStream(), output, 0L, length,
                    flushEach = true,
                )
                bytesServed.addAndGet(served)
                output.flush()
                log("Sent live ${humanBytes(served)} to TV")
            }
        }
        }
        return keepAlive
    }

    private fun serveUpstream(
        output: BufferedOutputStream,
        url: String,
        method: String,
        rangeHeader: String?,
        up: Upstream,
        isPlaylistCandidate: Boolean,
    ): Boolean {
        if (up.isLive && url == up.url && !isPlaylistCandidate) {
            return serveLive(output, method, rangeHeader, up)
        }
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
        val requestBuilder = Request.Builder().url(url).tag(up.url)
            .header("User-Agent", up.userAgent)
            .header("Accept", "*/*")
        // Custom headers (cookies/referer) only to the upstream
        // host itself, never to a segment CDN/other host.
        val sameHost = runCatching {
            java.net.URI(url).host?.equals(
                java.net.URI(up.url).host, ignoreCase = true,
            ) == true
        }.getOrDefault(false)
        if (sameHost) {
            up.headers.forEach { (name, value) ->
                runCatching { requestBuilder.header(name, value) }
            }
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
        registerActive(call)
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
                val text = body.byteStream().use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (out.size() + read > 4 * 1024 * 1024) {
                            writeSimple(output, 502, "Bad Gateway")
                            return false
                        }
                        out.write(buffer, 0, read)
                    }
                    out.toString(Charsets.UTF_8.name())
                }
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
            // Audit2 #24: unknown total still honours the
            // range (206 + Content-Range /*), never a 200 slice.
            val wanted = parseRange(rangeHeader, total)
                ?: if (total <= 0L) {
                    parseRangeUnknown(rangeHeader)
                } else {
                    null
                }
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
                    val end = if (
                        wanted.endInclusive == Long.MAX_VALUE
                    ) {
                        wanted.start +
                            body.contentLength().coerceAtLeast(1L) - 1
                    } else {
                        wanted.endInclusive
                    }
                    contentRange = resp.header("Content-Range")
                        ?: "bytes ${wanted.start}-$end/" +
                        if (total > 0L) "$total" else "*"
                }
                wanted != null -> {
                    // Server ignored Range and sent the whole
                    // file: slice it here so the TV still gets
                    // a real 206 (Samsung errors without it).
                    status = 206
                    statusText = "Partial Content"
                    skip = wanted.start
                    serveLength = if (
                        wanted.endInclusive == Long.MAX_VALUE
                    ) {
                        -1L
                    } else {
                        wanted.length
                    }
                    val endText = if (
                        wanted.endInclusive == Long.MAX_VALUE
                    ) {
                        "*"
                    } else {
                        "${wanted.endInclusive}"
                    }
                    contentRange =
                        "bytes ${wanted.start}-$endText/" +
                        if (total > 0L) "$total" else "*"
                    log("Server ignored Range; slicing on phone")
                }
                else -> {
                    serveLength = body.contentLength()
                }
            }
            val chunked = !isHead && serveLength < 0L
            writeHeaders(
                output, status, statusText, mime,
                // HEAD unknown total: omit length, never 0.
                if (isHead) total else serveLength,
                contentRange, up.isLive,
                headOnly = isHead,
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
            // Truncated body: keep-alive would corrupt next reply.
            return serveLength < 0L || served >= serveLength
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
        flushEach: Boolean = false,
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
            // Live flushes every chunk: waiting ~1MB before the
            // first flush starved the TV decoder into its error
            // dialog on slow starts. VOD flushes periodically.
            if (flushEach ||
                served % (1024 * 1024L) < buffer.size
            ) {
                output.flush()
            }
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
        connectionClose: Boolean = false,
        headOnly: Boolean = false,
    ) {
        val head = buildString {
            append("HTTP/1.1 $status $statusText\r\n")
            append("Content-Type: $mime\r\n")
            if (contentLength >= 0L) {
                append("Content-Length: $contentLength\r\n")
            } else if (!headOnly) {
                append("Transfer-Encoding: chunked\r\n")
            }
            // Live advertises byte ranges over its finite
            // length (file illusion); "none" contradicted the
            // DIDL OP and Samsung refused the stream.
            append("Accept-Ranges: bytes\r\n")
            if (isLive) {
                append("realTimeInfo.dlna.org: DLNA.ORG_TLAG=*\r\n")
            }
            if (contentRange != null) {
                append("Content-Range: $contentRange\r\n")
            }
            append("transferMode.dlna.org: Streaming\r\n")
            append(
                "contentFeatures.dlna.org: " +
                    "${contentFeatures(isLive)}\r\n",
            )
            // Samsung generations that ignore DIDL CaptionInfoEx
            // read the sidecar URL from this response header on
            // the video HEAD/GET instead (opt-in sidecar only).
            val captionUrl = subtitleUrl()
            if (captionUrl.isNotBlank()) {
                append("CaptionInfo.sec: $captionUrl\r\n")
            }
            append("Server: Streamora DLNA Relay\r\n")
            append(
                "Connection: " +
                    (if (connectionClose) "close" else "keep-alive") +
                    "\r\n",
            )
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

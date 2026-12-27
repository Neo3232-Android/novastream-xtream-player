package com.neo.novastream.data

import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Buffer durations (ms) tuned for fast first frame, then deep buffering. */
data class BufferTuning(
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val bufferForPlaybackMs: Int,
    val bufferForPlaybackAfterRebufferMs: Int,
    val backBufferMs: Int,
    val targetBufferBytes: Int,
)

object PlaybackTuning {
    @Volatile var memoryClassMb: Int = 0
    fun forProfile(profile: BufferProfile): BufferTuning { val base = when (profile) {
        // Fast first frame, modest ceiling, short seek-back cache.
        BufferProfile.LOW ->
            BufferTuning(8_000, 30_000, 300, 700, 15_000, 96 * 1024 * 1024)
        // Default: start on ~0.5s of media instead of waiting for
        // a full second, recover on 1.6s after a stall, then keep
        // buffering up to 90s ahead so brief network dips do not
        // stall playback. 30s back buffer makes -10s / seek-back
        // instant instead of refetching from the server.
        BufferProfile.DEFAULT ->
            BufferTuning(20_000, 90_000, 400, 900, 30_000, 256 * 1024 * 1024)
        // High: still starts fast, buffers deepest for unstable
        // servers, and retains more behind the playhead.
        BufferProfile.HIGH ->
            BufferTuning(30_000, 180_000, 500, 1_600, 45_000, 384 * 1024 * 1024)
    }
        return base.copy(targetBufferBytes = MemoryScaling.bufferCapBytes(memoryClassMb, base.targetBufferBytes))
    }

    /**
     * Capable devices buffer by TIME again (pre-v1.2.197 feel):
     * the v197 byte cap governing on a high-bitrate title held
     * far less than 90s ahead, so seeks landed outside the
     * buffer and refetched. Low-memory devices keep the byte
     * cap governing for safety.
     */
    fun prioritizeTimeOverSize(): Boolean =
        memoryClassMb == 0 || memoryClassMb >= 384

    /**
     * Container MIME from the URL *path* suffix only.
     *
     * The old substring check could force HLS/DASH/TS from a query
     * string or credential-looking path segment, sending ExoPlayer
     * down the wrong media-source path and making loading crawl.
     * Returning the real Matroska/WebM/MP4 type also lets the
     * progressive source pick its extractor immediately instead
     * of sniffing. Unknown/no extension returns null (sniff).
     */
    fun mimeTypeFor(url: String): String? {
        val path = url.substringBefore('?').substringBefore('#')
            .trimEnd('/')
        val segment = path.substringAfterLast('/')
        val extension = segment.substringAfterLast('.', "")
            .lowercase()
        return when (extension) {
            "m3u8" -> "application/x-mpegURL"
            "mpd" -> "application/dash+xml"
            "ts", "m2ts", "mts" -> "video/mp2t"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "mp4", "m4v" -> "video/mp4"
            else -> null
        }
    }

    /** Origin only (scheme://host:port/) — never carries credentials. */
    fun originOf(url: String): String? {
        val parsed = url.toHttpUrlOrNull() ?: return null
        return parsed.newBuilder()
            .encodedPath("/")
            .query(null)
            .fragment(null)
            .build()
            .toString()
    }
}

/** DNS with a short TTL cache so repeat plays skip resolver latency. */
class CachingDns(
    private val delegate: Dns = Dns.SYSTEM,
    private val ttlMs: Long = 5 * 60 * 1000L,
    private val nowMs: () -> Long = System::currentTimeMillis,
) : Dns {
    private data class Entry(val addresses: List<InetAddress>, val expiresAt: Long)

    private val cache = ConcurrentHashMap<String, Entry>()

    override fun lookup(hostname: String): List<InetAddress> {
        val now = nowMs()
        cache[hostname]?.let { if (it.expiresAt > now) return it.addresses }
        val fresh = delegate.lookup(hostname)
        if (fresh.isNotEmpty()) {
            // Audit2 #42/P3: bounded — expired entries are swept
            // and the cache is capped, so a long session touching
            // many hosts cannot grow it forever. Stale entries
            // are never served past TTL (checked above).
            if (cache.size >= MAX_ENTRIES) {
                cache.entries.removeIf { it.value.expiresAt <= now }
                if (cache.size >= MAX_ENTRIES) cache.clear()
            }
            cache[hostname] = Entry(fresh, now + ttlMs)
        }
        return fresh
    }

    companion object {
        const val MAX_ENTRIES = 128
    }
}

/**
 * One shared HTTP stack for playback: connection pool + keepalive and
 * cached DNS are reused across titles instead of a cold client (and cold
 * TCP/TLS handshake) for every play.
 */
object PlaybackNet {
    private val pool = ConnectionPool(16, 5, TimeUnit.MINUTES)
    private val dns = CachingDns()

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(pool)
        .dns(dns)
        .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(false)
        .addInterceptor(CredentialRedirect.interceptor())
        .build()

    private val lastPreconnect = ConcurrentHashMap<String, Long>()

    /**
     * Warm DNS + TCP (+TLS) to the stream origin while the user is still
     * on the detail screen, so pressing Play skips the handshake. Sends
     * only a HEAD to "/" — no credentials, no stream URL. Throttled per
     * host; failures are silent (playback will just connect normally).
     */
    fun preconnect(streamUrl: String) {
        val origin = PlaybackTuning.originOf(streamUrl) ?: return
        val now = System.currentTimeMillis()
        val last = lastPreconnect[origin] ?: 0L
        if (now - last < 60_000L) return
        // Bounded throttle map (audit2 #42): sweep stale origins.
        if (lastPreconnect.size >= 64) {
            lastPreconnect.entries.removeIf {
                now - it.value >= 60_000L
            }
            if (lastPreconnect.size >= 64) lastPreconnect.clear()
        }
        lastPreconnect[origin] = now
        val request = Request.Builder().url(origin).head().build()
        client.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: java.io.IOException) = Unit
            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                response.close()
            }
        })
    }
}

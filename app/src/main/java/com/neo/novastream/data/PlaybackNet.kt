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
)

object PlaybackTuning {
    fun forProfile(profile: BufferProfile): BufferTuning = when (profile) {
        // Start after ~0.5s of media; keep a modest ceiling.
        BufferProfile.LOW -> BufferTuning(8_000, 30_000, 500, 1_000)
        // Default: ~1s to first frame, then buffer up to 90s ahead so
        // brief network dips don't stall playback.
        BufferProfile.DEFAULT -> BufferTuning(20_000, 90_000, 1_000, 2_000)
        // High: still starts fast, buffers deepest for unstable servers.
        BufferProfile.HIGH -> BufferTuning(30_000, 180_000, 1_500, 3_000)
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
        if (fresh.isNotEmpty()) cache[hostname] = Entry(fresh, now + ttlMs)
        return fresh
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
        .followRedirects(true)
        .followSslRedirects(false)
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

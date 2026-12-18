package com.neo.novastream.data

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import java.io.File
import java.io.IOException

/**
 * googlevideo throttles (and on PO-token-gated clients outright
 * 403s) open-ended range reads: verified live 2026-12-15 against
 * the Hershey official trailer — `Range: bytes=0-` returned 403
 * while bounded 1 MiB ranges served at ~5 Mbps. ExoPlayer's
 * progressive loader reads open-ended, so mid-trailer it starves
 * and rebuffers even at 720p/1.4 Mbps. This source caps every
 * upstream HTTP request at [CHUNK_BYTES] and stitches the chunks
 * back into one seamless stream, reporting the true total length
 * from Content-Range so seeking/duration stay correct.
 */
@UnstableApi
class ChunkedRangeDataSource(
    private val upstreamFactory: DataSource.Factory,
    private val chunkBytes: Long = CHUNK_BYTES,
) : BaseDataSource(true) {

    private var spec: DataSpec? = null
    private var upstream: DataSource? = null
    private var position = 0L
    /** Bytes left in the whole requested range; -1 while unknown. */
    private var remainingTotal = -1L
    private var remainingInChunk = 0L
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        spec = dataSpec
        position = dataSpec.position
        remainingTotal = dataSpec.length
        openChunk()
        opened = true
        transferStarted(dataSpec)
        return remainingTotal
    }

    private fun openChunk() {
        val dataSpec = spec ?: throw IOException("openChunk before open")
        upstream?.let { runCatching { it.close() } }
        upstream = null
        val length = when {
            remainingTotal in 0..chunkBytes -> remainingTotal
            else -> chunkBytes
        }
        if (length == 0L) {
            remainingInChunk = 0L
            return
        }
        val subSpec = dataSpec.buildUpon()
            .setPosition(position)
            .setLength(length)
            .build()
        val source = upstreamFactory.createDataSource()
        val served = try {
            source.open(subSpec)
        } catch (e: Exception) {
            runCatching { source.close() }
            throw e
        }
        upstream = source
        remainingInChunk = if (served == C.LENGTH_UNSET.toLong()) {
            length
        } else {
            minOf(served, length)
        }
        if (remainingTotal == C.LENGTH_UNSET.toLong()) {
            // True total from "Content-Range: bytes a-b/total".
            val total = source.responseHeaders.entries
                .firstOrNull { it.key.equals("Content-Range", true) }
                ?.value?.firstOrNull()
                ?.substringAfter('/', "")
                ?.toLongOrNull()
            remainingTotal = when {
                total != null && total > position -> total - position
                served in 0 until chunkBytes -> served
                else -> remainingInChunk
            }
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        // Iterative with a no-progress guard: recursion on repeated
        // immediate-EOF chunks could stack-overflow.
        var guard = 0
        while (true) {
            if (remainingTotal == 0L) return C.RESULT_END_OF_INPUT
            while (remainingInChunk == 0L) {
                if (++guard > 4) return C.RESULT_END_OF_INPUT
                openChunk()
                if (remainingInChunk == 0L && remainingTotal == 0L) {
                    return C.RESULT_END_OF_INPUT
                }
            }
            val toRead = minOf(length.toLong(), remainingInChunk).toInt()
            val read = upstream?.read(buffer, offset, toRead)
                ?: return C.RESULT_END_OF_INPUT
            if (read == C.RESULT_END_OF_INPUT || read == 0) {
                remainingInChunk = 0L
                if (++guard > 4) return C.RESULT_END_OF_INPUT
                continue
            }
            position += read
            remainingInChunk -= read
            if (remainingTotal > 0) remainingTotal -= read
            bytesTransferred(read)
            return read
        }
    }

    override fun getUri(): Uri? = upstream?.uri ?: spec?.uri

    override fun close() {
        runCatching { upstream?.close() }
        upstream = null
        spec = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    companion object {
        const val CHUNK_BYTES = 1024L * 1024L
    }
}

@UnstableApi
class ChunkedRangeDataSourceFactory(
    private val upstreamFactory: DataSource.Factory,
) : DataSource.Factory {
    override fun createDataSource(): DataSource =
        ChunkedRangeDataSource(upstreamFactory)
}

/**
 * On-disk trailer segment cache (150 MB LRU). Keyed by
 * videoId+quality, not the expiring googlevideo URL, so repeat
 * plays and the detail-page warm-up serve the first seconds
 * instantly from disk instead of re-buffering.
 */
@UnstableApi
object TrailerMediaCache {
    @Volatile
    private var cache: SimpleCache? = null

    fun get(context: Context): SimpleCache =
        cache ?: synchronized(this) {
            cache ?: SimpleCache(
                File(context.cacheDir, "trailer-media"),
                LeastRecentlyUsedCacheEvictor(150L * 1024 * 1024),
                StandaloneDatabaseProvider(context),
            ).also { cache = it }
        }

    // Stable by height only: qualityLabel varies between resolves
    // ("720p" vs "hd720"), which orphaned the preloaded cache.
    fun key(videoId: String, stream: TrailerStream, audio: Boolean): String =
        "trailer-$videoId-${stream.height}" +
            if (audio) "-audio" else "-video"

    /** Cache -> chunked-range -> OkHttp data source factory. */
    fun factory(context: Context, userAgent: String): DataSource.Factory {
        val http = OkHttpDataSource.Factory(PlaybackNet.client)
            .setUserAgent(userAgent)
        return CacheDataSource.Factory()
            .setCache(get(context))
            .setUpstreamDataSourceFactory(ChunkedRangeDataSourceFactory(http))
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    /**
     * Pull the first [bytes] of a stream into the cache (detail-page
     * preload), so tapping Trailer starts from disk. Blocking; call
     * on IO. Never throws, never logs URLs.
     */
    fun warm(
        context: Context,
        videoId: String,
        stream: TrailerStream,
        audio: Boolean,
        bytes: Long,
        shouldContinue: () -> Boolean = { true },
    ) {
        val url = if (audio) stream.audioUrl else stream.videoUrl
        if (url.isNullOrBlank() || bytes <= 0L) return
        runCatching {
            val source = factory(
                context,
                stream.userAgent ?: TrailerSearch.FALLBACK_UA,
            ).createDataSource()
            try {
                source.open(
                    DataSpec.Builder()
                        .setUri(url)
                        .setLength(bytes)
                        .setKey(key(videoId, stream, audio))
                        .build()
                )
                val buffer = ByteArray(64 * 1024)
                var left = bytes
                // Playback starting flips shouldContinue off:
                // stop within one 64KiB read instead of pulling
                // the full ~4MiB against the real stream.
                while (left > 0 && shouldContinue()) {
                    val read = source.read(
                        buffer, 0, minOf(buffer.size.toLong(), left).toInt(),
                    )
                    if (read <= 0) break
                    left -= read
                }
            } finally {
                runCatching { source.close() }
            }
        }
    }

    /**
     * Clear every cached trailer segment through the cache
     * itself (Batch A honest cache UI). Deleting the directory
     * under a live SimpleCache would corrupt its index; when the
     * cache was never opened this session, removing the folder
     * is safe. Blocking; call on IO.
     */
    fun clear(context: Context) {
        val existing = cache
        if (existing == null) {
            runCatching {
                File(context.cacheDir, "trailer-media").deleteRecursively()
            }
            return
        }
        runCatching {
            // Copy: removeResource mutates the key set.
            existing.keys.toList().forEach { key ->
                runCatching { existing.removeResource(key) }
            }
        }
    }
}

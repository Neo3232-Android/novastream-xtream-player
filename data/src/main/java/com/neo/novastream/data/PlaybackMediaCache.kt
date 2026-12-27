package com.neo.novastream.data

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.okhttp.OkHttpDataSource
import android.net.Uri
import androidx.media3.database.StandaloneDatabaseProvider
import java.io.File
import java.security.MessageDigest

/**
 * Bounded on-disk cache for VOD/series playback ranges.
 *
 * Why: on a max-1 Xtream account, every seek outside the
 * in-memory buffer and every recovery reload opens another
 * stream connection while the server may still be holding the
 * previous one. Caching the ranges already fetched means
 * seek-back, seek-forward into downloaded media, subtitle
 * changes and recovery reloads can reuse bytes instead of
 * fighting for the single connection again. Live is never
 * cached (stale segments / live-edge damage); the player only
 * installs this factory for movies, episodes and catch-up.
 *
 * Cache keys are SHA-256 hashes of the request URI: Xtream
 * URLs embed credentials, and neither the key nor the cache
 * index may store them in plain text. Different copies /
 * qualities have different URLs, so they never alias.
 */
@UnstableApi
object PlaybackMediaCache {

    const val MAX_BYTES = 768L * 1024L * 1024L
    const val DIR_NAME = "playback-media"

    @Volatile
    private var cache: SimpleCache? = null

    fun get(context: Context): SimpleCache =
        cache ?: synchronized(this) {
            cache ?: SimpleCache(
                File(context.cacheDir, DIR_NAME),
                LeastRecentlyUsedCacheEvictor(MAX_BYTES),
                StandaloneDatabaseProvider(context),
            ).also { cache = it }
        }

    /**
     * Opaque, credential-free cache key for one request.
     * Deferred playback-cache validator: when a content
     * validator (ETag/Last-Modified+length) is known it joins
     * the key, so a replaced file at the same URL can never
     * splice old ranges with new ones. The v2 prefix also
     * orphans pre-validator entries once (LRU reclaims them).
     */
    fun keyFor(uri: String, validator: String = ""): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(
                (uri + "\n" + validator)
                    .toByteArray(Charsets.UTF_8),
            )
        return "vod2-" + digest.joinToString("") {
            "%02x".format(it)
        }
    }

    private val keyFactory = CacheKeyFactory { spec: DataSpec ->
        // An explicit DataSpec key (trailers/downloads) wins;
        // playback requests carry none, so hash the URI.
        spec.key ?: keyFor(spec.uri.toString())
    }

    /**
     * Cache -> [upstream] factory. Cache errors are ignored
     * (playback falls through to network) and reads never block
     * waiting for another writer: on max-1, waiting is exactly
     * the stall this cache exists to prevent.
     */
    fun factory(
        context: Context,
        upstream: DataSource.Factory,
    ): DataSource.Factory =
        CacheDataSource.Factory()
            .setCache(get(context))
            .setUpstreamDataSourceFactory(upstream)
            .setCacheKeyFactory(keyFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    /** Bounded next-episode head prewarm during auto-next countdown.
     * Caller guarantees current playback ENDED (max-1 slot free).
     * Progressive VOD only; never live/HLS/DASH/local. */
    suspend fun prewarmHead(context: Context, url: String, userAgent: String, headers: Map<String,String> = emptyMap(), maxBytes: Long = 24L*1024*1024) {
        if (!url.startsWith("http") || url.contains(".m3u8", true) || url.contains(".mpd", true)) return
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            // Audit2 #18: CacheWriter.cache() blocks; the
            // progress listener makes countdown cancellation
            // actually stop pulling next-episode bytes.
            val job = kotlinx.coroutines.currentCoroutineContext()[
                kotlinx.coroutines.Job
            ]
            try {
                val upstream = OkHttpDataSource.Factory(PlaybackNet.client)
                    .setUserAgent(userAgent)
                    .apply { if (headers.isNotEmpty()) setDefaultRequestProperties(headers) }
                val dataSource = factory(context, upstream).createDataSource() as CacheDataSource
                val spec = DataSpec.Builder().setUri(Uri.parse(url)).setLength(maxBytes).setKey(keyFor(url)).build()
                CacheWriter(
                    dataSource, spec, null,
                    CacheWriter.ProgressListener { _, _, _ ->
                        if (job?.isCancelled == true) {
                            throw kotlinx.coroutines
                                .CancellationException(
                                    "prewarm cancelled",
                                )
                        }
                    },
                ).cache()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Prewarm is best-effort warmth only.
            }
        }
    }

    /** Clear through the cache itself; never delete under it. */
    fun clear(context: Context) {
        val existing = cache
        if (existing == null) {
            runCatching {
                File(context.cacheDir, DIR_NAME).deleteRecursively()
            }
            return
        }
        runCatching {
            existing.keys.toList().forEach { key ->
                runCatching { existing.removeResource(key) }
            }
        }
    }
}

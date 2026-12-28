package com.neo.novastream

import android.app.Application
import coil3.EventListener
import coil3.getExtra
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.neo.novastream.data.MemoryScaling
import com.neo.novastream.data.PosterLoads
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath

/**
 * Coil singleton factory MUST live on the Application
 * class (Coil 3 contract). It previously sat on
 * MainActivity, so Coil silently used its DEFAULT
 * loader: the PosterLoads gate never yielded to poster
 * loads, tuned caches/dispatcher/UA/art-safety
 * interceptors never ran (found in v1.2.309 bisect
 * audit). Disk directory keeps Coil's default name so
 * the existing poster disk cache survives activation.
 */
class NovaApplication : Application(),
    SingletonImageLoader.Factory {

    override fun onCreate() {
        super.onCreate()
        // v1.2.310 orphaned posters in coil3_image_cache;
        // live cache is image_cache again. Delete orphan
        // off-main once.
        Thread {
            runCatching {
                java.io.File(cacheDir, "coil3_image_cache")
                    .deleteRecursively()
            }
        }.start()
    }

/**
 * Coil loader with a descriptive User-Agent for Wikimedia hosts.
 * ROOT CAUSE of missing actor photos: Coil's default OkHttp UA
 * ("okhttp/...") gets HTTP 403 from upload.wikimedia.org and
 * commons.wikimedia.org (verified live), so every resolved
 * Wikidata photo silently failed to load and initials showed.
 */
override fun newImageLoader(context: android.content.Context): ImageLoader {
    val uaInterceptor = Interceptor { chain ->
        val host = chain.request().url.host
        val request = if (
            host.endsWith("wikimedia.org") || host.endsWith("wikipedia.org") ||
            host.endsWith("openverse.org")
        ) {
            chain.request().newBuilder()
                .header(
                    "User-Agent",
                    com.neo.novastream.data.Updater.userAgent(),
                )
                .build()
        } else {
            chain.request()
        }
        chain.proceed(request)
    }
    return ImageLoader.Builder(context)
        // Poster priority (v1.2.123): report every image load
        // so background rating prefetch yields while posters
        // are loading instead of competing with them.
        .eventListener(object : EventListener() {
            override fun onStart(request: ImageRequest) {
                if (!request.getExtra(com.neo.novastream.ui.PrefetchExtraKey)) PosterLoads.onStart()
            }
            override fun onSuccess(
                request: ImageRequest, result: SuccessResult,
            ) {
                if (!request.getExtra(com.neo.novastream.ui.PrefetchExtraKey)) {
                    PosterLoads.onFinish(
                        memoryCacheHit = result.dataSource ==
                            coil3.decode.DataSource.MEMORY_CACHE,
                    )
                }
            }
            override fun onError(
                request: ImageRequest, result: ErrorResult,
            ) {
                if (!request.getExtra(com.neo.novastream.ui.PrefetchExtraKey)) PosterLoads.onFinish()
            }
            override fun onCancel(request: ImageRequest) {
                if (!request.getExtra(com.neo.novastream.ui.PrefetchExtraKey)) PosterLoads.onFinish()
            }
        })
        // Coil 3 has no decoder/fetcher dispatcher knobs;
        // OkHttp per-host caps below bound fetch parallelism.
        .components {
            add(
                OkHttpNetworkFetcherFactory(
                    callFactory = {
                        OkHttpClient.Builder()
                            // Audit1 #32/#33: art URLs are
                            // untrusted (provider catalog /
                            // metadata answers). Never let
                            // the image loader probe private
                            // LAN hosts, and never fetch a
                            // credentialed URL whose
                            // credential Coil would persist
                            // in its disk-cache key. The
                            // card falls back to monogram /
                            // canonical record art.
                            .addInterceptor { chain ->
                                val url = chain.request().url
                                if (com.neo.novastream.data
                                        .ArtUrlSafety
                                        .isPrivateOrLocalHost(
                                            url.host,
                                        ) ||
                                    com.neo.novastream.data
                                        .ArtUrlSafety
                                        .isCredentialed(
                                            url.toString(),
                                        )
                                ) {
                                    throw java.io.IOException(
                                        "blocked art host",
                                    )
                                }
                                chain.proceed(chain.request())
                            }
                            .addInterceptor(uaInterceptor)
                            // Art URLs are effectively
                            // immutable + picture-hash keyed;
                            // ordinary short-expiry headers
                            // must not defeat Coil's disk
                            // cache (Coil 3 has no
                            // respectCacheHeaders knob) —
                            // but an explicit no-store /
                            // no-cache / private directive
                            // is kept (audit1 #32): the
                            // origin said do not retain it.
                            .addNetworkInterceptor { chain ->
                                val response =
                                    chain.proceed(chain.request())
                                if (com.neo.novastream.data
                                        .ArtUrlSafety
                                        .mayStripCacheHeaders(
                                            response.header(
                                                "Cache-Control",
                                            ),
                                            response.header(
                                                "Pragma",
                                            ),
                                        )
                                ) {
                                    response.newBuilder()
                                        .removeHeader(
                                            "Cache-Control",
                                        )
                                        .removeHeader("Expires")
                                        .removeHeader("Pragma")
                                        .build()
                                } else {
                                    response
                                }
                            }
                            .connectTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
                            .readTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
                            // v1.2.57 scroll audit: default
                            // dispatcher caps 5 requests/host, so
                            // posters entering during a fling
                            // queued behind flung-past requests.
                            .dispatcher(
                                okhttp3.Dispatcher().apply {
                                    maxRequests = 32
                                    // Batch 4 (audit #15): 8/host
                                    // (was 4, below OkHttp's
                                    // default 5) so a cold fling
                                    // queues less; GT 6 verifies.
                                    maxRequestsPerHost = 8
                                }
                            )
                            .connectionPool(
                                okhttp3.ConnectionPool(
                                    16, 5, java.util.concurrent.TimeUnit.MINUTES
                                )
                            )
                            .build()
                    },
                )
            )
        }
        .memoryCache {
            MemoryCache.Builder()
                .maxSizePercent(context, MemoryScaling.imageMemoryPercent(memoryClassMb(context)))
                .build()
        }
        .diskCache {
            DiskCache.Builder()
                .directory(context.cacheDir.resolve("image_cache").toOkioPath())
                // ~150 MB combined cache budget (v1.2.50): 100 MB
                // image disk (Coil LRU) + 50 MB catalogs. Memory
                // cache stays 25% so posters remain instant.
                .maxSizeBytes(MemoryScaling.imageDiskBytes(memoryClassMb(context)))
                .build()
        }
        .build()
}


private fun memoryClassMb(context: android.content.Context): Int =
    runCatching {
        val am = context.getSystemService(android.app.ActivityManager::class.java)
        if (am.isLowRamDevice) minOf(am.memoryClass, 192) else am.largeMemoryClass
    }.getOrDefault(0)

}

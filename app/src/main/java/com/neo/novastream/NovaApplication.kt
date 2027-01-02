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
import com.neo.novastream.data.Diagnostics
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
 * audit). Disk directory is Coil 3.7's REAL default
 * name, coil3_disk_cache (verified in the coil-core
 * AAR): v1.2.310 pointed at coil3_image_cache and
 * v1.2.312 at image_cache, both cold orphans, while
 * the warm pre-310 cache sat unused on device and
 * every poster re-downloaded (v1.2.316 root).
 */
class NovaApplication : Application(),
    SingletonImageLoader.Factory {

    override fun onCreate() {
        super.onCreate()
        // Always-on crash recorder first, before any other
        // startup work can crash (approved 2026-12-28).
        Diagnostics.init(this)
        // Delete the two cold orphan dirs (v1.2.310
        // coil3_image_cache, v1.2.312 image_cache) off-main,
        // once: a filesDir marker stops every cold start
        // re-walking cache dirs. The live coil3_disk_cache
        // is never touched here.
        Thread {
            runCatching {
                val marker = java.io.File(
                    filesDir, "coil_orphan_cleanup_v316",
                )
                if (!marker.exists()) {
                    java.io.File(cacheDir, "coil3_image_cache")
                        .deleteRecursively()
                    java.io.File(cacheDir, "image_cache")
                        .deleteRecursively()
                    marker.createNewFile()
                }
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
                if (request.getExtra(com.neo.novastream.ui.PrefetchExtraKey)) {
                    PosterLoads.onPrefetchStart()
                } else {
                    PosterLoads.onStart()
                }
            }
            override fun onSuccess(
                request: ImageRequest, result: SuccessResult,
            ) {
                if (request.getExtra(com.neo.novastream.ui.PrefetchExtraKey)) {
                    PosterLoads.onPrefetchFinish()
                } else {
                    PosterLoads.onFinish(
                        memoryCacheHit = result.dataSource ==
                            coil3.decode.DataSource.MEMORY_CACHE,
                    )
                }
            }
            override fun onError(
                request: ImageRequest, result: ErrorResult,
            ) {
                if (request.getExtra(com.neo.novastream.ui.PrefetchExtraKey)) {
                    PosterLoads.onPrefetchFinish()
                } else {
                    PosterLoads.onFinish()
                }
            }
            override fun onCancel(request: ImageRequest) {
                if (request.getExtra(com.neo.novastream.ui.PrefetchExtraKey)) {
                    PosterLoads.onPrefetchFinish()
                } else {
                    PosterLoads.onFinish()
                }
            }
        })
        // 120Hz overhaul: bound decode parallelism (Coil 3.7
        // decoderCoroutineContext verified in pinned jar).
        // Unbounded decode fed by 12 fetches competed with
        // scroll frames (Browse posterPending 22, unknown
        // spikes). Fetch caps below stay 12/6.
        .decoderCoroutineContext(
            kotlinx.coroutines.Dispatchers.IO
                .limitedParallelism(3)
        )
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
                                    // Trace v1.2.407: browse
                                    // poster pending hit 33 with
                                    // unknown-phase decode spikes;
                                    // 16/8 let too many decodes
                                    // compete with scroll frames.
                                    // 12/6 still leaves >=8 slots
                                    // for visible posters after
                                    // the 4-capped prefetch.
                                    maxRequests = 12
                                    maxRequestsPerHost = 6
                                }
                            )
                            .connectionPool(
                                okhttp3.ConnectionPool(
                                    8, 5, java.util.concurrent.TimeUnit.MINUTES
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
                .directory(context.cacheDir.resolve("coil3_disk_cache").toOkioPath())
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

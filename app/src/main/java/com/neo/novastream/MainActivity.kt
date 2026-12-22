package com.neo.novastream

import android.app.PictureInPictureParams
import android.os.Bundle
import android.util.Rational
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.compose.viewModel
import com.neo.novastream.data.AppLog
import com.neo.novastream.data.CacheBudget
import com.neo.novastream.data.Diagnostics
import com.neo.novastream.data.MemoryScaling
import com.neo.novastream.data.PlaybackTuning
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.DeepLink
import com.neo.novastream.player.CastSupport
import com.neo.novastream.player.PlayerHolder
import com.neo.novastream.ui.AppViewModel
import com.neo.novastream.ui.NovaApp
import com.neo.novastream.ui.NovaToastHost
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import coil3.EventListener
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.neo.novastream.data.PosterLoads
import okhttp3.Interceptor
import com.google.android.gms.cast.framework.CastContext
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath

@androidx.media3.common.util.UnstableApi
class MainActivity : FragmentActivity(), SingletonImageLoader.Factory {

    // Same activity-scoped instance Compose uses via viewModel().
    private val vm: AppViewModel by viewModels()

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
                        "Streamora/1.2.10 (Android IPTV player; " +
                            "https://github.com/Neo3232-Android/streamora-downloads)",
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
                override fun onStart(request: ImageRequest) =
                    PosterLoads.onStart()
                override fun onSuccess(
                    request: ImageRequest, result: SuccessResult,
                ) = PosterLoads.onFinish(
                    memoryCacheHit = result.dataSource ==
                        coil3.decode.DataSource.MEMORY_CACHE,
                )
                override fun onError(
                    request: ImageRequest, result: ErrorResult,
                ) = PosterLoads.onFinish()
                override fun onCancel(request: ImageRequest) =
                    PosterLoads.onFinish()
            })
            // Bounded decode/fetch parallelism (v1.2.217):
            // Coil defaults ride Dispatchers.IO (64 threads)
            // shared with catalog/sync/rating IO during flings.
            .decoderDispatcher(
                kotlinx.coroutines.Dispatchers.IO
                    .limitedParallelism(4)
            )
            .fetcherDispatcher(
                kotlinx.coroutines.Dispatchers.IO
                    .limitedParallelism(8)
            )
            .components {
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = {
                            OkHttpClient.Builder()
                                .addInterceptor(uaInterceptor)
                                // v1.2.57 scroll audit: default
                                // dispatcher caps 5 requests/host, so
                                // posters entering during a fling
                                // queued behind flung-past requests.
                                .dispatcher(
                                    okhttp3.Dispatcher().apply {
                                        maxRequests = 32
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Gated logging: debug builds only, URLs redacted.
        AppLog.init(this)
        Diagnostics.init(this)
        PlaybackTuning.memoryClassMb = memoryClassMb(this)
        // Launcher shortcut / notification deep link (Batch D).
        vm.onDeepLink(DeepLink.fromIntent(intent))
        // Defensive: edge-to-edge must never take the app down at startup.
        runCatching { enableEdgeToEdge() }
        // Chromecast discovery/session resume (v1.2.63). Async init;
        // missing Play services module must never crash startup.
        // Shared executor + applicationContext: a fresh executor
        // per activity creation leaked a thread each time, and
        // the singleton must never retain this activity.
        runCatching {
            CastContext.getSharedInstance(
                applicationContext, CastSupport.executor,
            )
        }
        setContent {
            val vm: AppViewModel = viewModel()
            Box(modifier = Modifier.fillMaxSize()) {
                NovaApp(vm)
                // Premium toast overlay above every screen (v1.2.106).
                NovaToastHost()
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // singleTop: shortcut/notification taps land here.
        vm.onDeepLink(DeepLink.fromIntent(intent))
    }

    override fun onResume() {
        super.onResume()
        // Auto-pop the update dialog on every foreground when a newer
        // version exists (manual check in Settings also remains).
        vm.checkForUpdatesOnForeground()
        // Kill any stale auto-enter PiP params when browsing: PiP must
        // never trigger outside an actively playing player.
        if (!PlayerHolder.playerActive &&
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
        ) {
            runCatching {
                setPictureInPictureParams(
                    PictureInPictureParams.Builder()
                        .setAspectRatio(Rational(16, 9))
                        .setAutoEnterEnabled(false)
                        .build()
                )
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (CatalogQuery.shouldAutoPip(
                playerActive = PlayerHolder.playerActive,
                isPlaying = PlayerHolder.isPlaying,
                autoPipEnabled = PlayerHolder.autoPipEnabled,
                alreadyInPip = isInPictureInPictureMode,
            )
        ) {
            runCatching {
                enterPictureInPictureMode(
                    // Params from the player carry aspect ratio +
                    // remote actions (play/pause, ±10s).
                    PlayerHolder.pipParams
                        ?: PictureInPictureParams.Builder()
                            .setAspectRatio(Rational(16, 9))
                            .build()
                )
            }
        } else if (android.os.Build.VERSION.SDK_INT >=
            android.os.Build.VERSION_CODES.S
        ) {
            runCatching {
                setPictureInPictureParams(
                    PictureInPictureParams.Builder()
                        .setAspectRatio(Rational(16, 9))
                        .setAutoEnterEnabled(false)
                        .build()
                )
            }
        }
    }
}

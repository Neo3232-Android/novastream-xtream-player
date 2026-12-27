package com.neo.novastream

import android.app.PictureInPictureParams
import android.os.Bundle
import android.util.Rational
import androidx.appcompat.app.AppCompatActivity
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
import com.neo.novastream.ui.checkForUpdatesOnForeground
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
import com.neo.novastream.data.DataUiBridge
import com.neo.novastream.data.UiData
import okhttp3.Interceptor
import com.google.android.gms.cast.framework.CastContext
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath

@androidx.media3.common.util.UnstableApi
class MainActivity : AppCompatActivity(), SingletonImageLoader.Factory {

    // Same activity-scoped instance Compose uses via viewModel().
    private val vm: AppViewModel by viewModels()

    // Cold-init staging (v1.2.227 audit B): Cast discovery and
    // the updater check used to run before/with the first
    // frame, competing with cold composition + first scroll.
    // Both now wait for first-frame + main-thread idle, with a
    // bounded fallback so a long fling cannot starve them.
    private var castInitDone = false
    private var updateCheckForwardedAtMs = 0L

    private fun runWhenIdle(fallbackMs: Long, block: () -> Unit) {
        var ran = false
        fun runOnce() {
            if (!ran) {
                ran = true
                block()
            }
        }
        window.decorView.post {
            android.os.Looper.myQueue().addIdleHandler {
                runOnce()
                false
            }
            window.decorView.postDelayed({ runOnce() }, fallbackMs)
        }
    }

    private fun initCastDeferred() {
        if (castInitDone) return
        castInitDone = true
        // Chromecast discovery/session resume (v1.2.63). Async
        // init; missing Play services module must never crash.
        // Shared executor + applicationContext: a fresh executor
        // per activity creation leaked a thread each time, and
        // the singleton must never retain this activity.
        // CastSupport reads are nullable-safe before this lands.
        runCatching {
            CastContext.getSharedInstance(
                applicationContext, CastSupport.executor,
            )
        }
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
                                        maxRequests = 16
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Gated logging: debug builds only, URLs redacted.
        // :ui reads data singletons through the :core bridge
        // (integration K); install before first composition.
        UiData.bridge = DataUiBridge
        // Canonical Art Record batch 2/6: publish persisted
        // records to the UI snapshot before Home paints.
        com.neo.novastream.data.ArtRecordResolver.preload(this)
        AppLog.init(this)
        Diagnostics.init(this)
        PlaybackTuning.memoryClassMb = memoryClassMb(this)
        // Launcher shortcut / notification deep link (Batch D).
        vm.onDeepLink(DeepLink.fromIntent(intent))
        // Defensive: edge-to-edge must never take the app down at startup.
        runCatching { enableEdgeToEdge() }
        // 120Hz vote before first frame: applying after
        // NovaApp composed ran splash/first scroll at the
        // system vote, then switched mode mid-composition.
        com.neo.novastream.ui.RefreshRate.apply(
            this,
            com.neo.novastream.ui.RefreshRate.savedOption(this),
        )
        setContent {
            val vm: AppViewModel = viewModel()
            Box(modifier = Modifier.fillMaxSize()) {
                NovaApp(vm)
                // Premium toast overlay above every screen (v1.2.106).
                NovaToastHost()
            }
        }
        // After first frame + idle (4s fallback): Cast init
        // must not compete with cold composition/scroll.
        runWhenIdle(fallbackMs = 4_000) { initCastDeferred() }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // singleTop: shortcut/notification taps land here.
        vm.onDeepLink(DeepLink.fromIntent(intent))
    }

    override fun onResume() {
        super.onResume()
        // Auto-pop the update dialog on foreground when a newer
        // version exists (manual check in Settings also remains).
        // Staged (v1.2.227 audit B): first check waits for
        // first-frame/idle instead of landing in the cold-init
        // herd, and rapid resume cycles (dialogs, PiP, split
        // screen) coalesce instead of stacking delayed checks.
        // The dialog state itself lives in the ViewModel, so a
        // coalesced resume never loses a known update.
        val nowMs = System.currentTimeMillis()
        if (nowMs - updateCheckForwardedAtMs >= 30_000L) {
            updateCheckForwardedAtMs = nowMs
            if (castInitDone) {
                vm.checkForUpdatesOnForeground()
            } else {
                runWhenIdle(fallbackMs = 4_000) {
                    vm.checkForUpdatesOnForeground()
                }
            }
        }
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

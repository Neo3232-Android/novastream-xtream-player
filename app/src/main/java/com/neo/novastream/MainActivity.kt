package com.neo.novastream

import android.app.PictureInPictureParams
import android.os.Bundle
import android.util.Rational
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.player.PlayerHolder
import com.neo.novastream.ui.AppViewModel
import com.neo.novastream.ui.NovaApp
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath

@androidx.media3.common.util.UnstableApi
class MainActivity : FragmentActivity(), SingletonImageLoader.Factory {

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
                        "Streamora/1.2.8 (Android IPTV player; " +
                            "https://github.com/Neo3232-Android/novastream-xtream-player)",
                    )
                    .build()
            } else {
                chain.request()
            }
            chain.proceed(request)
        }
        return ImageLoader.Builder(context)
            .components {
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = {
                            OkHttpClient.Builder()
                                .addInterceptor(uaInterceptor)
                                .build()
                        },
                    )
                )
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("image_cache").toOkioPath())
                    .maxSizeBytes(256L * 1024 * 1024)
                    .build()
            }
            .build()
    }


    /**
     * Request the highest display refresh rate (120/90Hz on GT 6).
     * Panel max still depends on device display settings.
     */
    fun applyRefreshRate(option: String) {
        runCatching {
            val display = if (android.os.Build.VERSION.SDK_INT >= 30) display
                else @Suppress("DEPRECATION") windowManager.defaultDisplay
            val modes = display?.supportedModes.orEmpty()
            if (modes.isEmpty()) return
            val target = when (option) {
                "120" -> 120f; "90" -> 90f; "60" -> 60f; else -> Float.MAX_VALUE
            }
            val current = display?.mode
            val best = modes
                .filter { current == null ||
                    (it.physicalWidth == current.physicalWidth &&
                        it.physicalHeight == current.physicalHeight) }
                .filter { it.refreshRate <= target + 1f }
                .maxByOrNull { it.refreshRate }
                ?: modes.maxByOrNull { it.refreshRate }
            if (best != null) {
                val attrs = window.attributes
                attrs.preferredDisplayModeId = best.modeId
                attrs.preferredRefreshRate = best.refreshRate
                window.attributes = attrs
            }
        }
    }

    /** Live read-back: (current Hz, max supported Hz at this resolution). */
    fun refreshRateInfo(): Pair<Float, Float> = runCatching {
        val display = if (android.os.Build.VERSION.SDK_INT >= 30) display
            else @Suppress("DEPRECATION") windowManager.defaultDisplay
        val current = display?.mode
        val max = display?.supportedModes.orEmpty()
            .filter { current == null ||
                (it.physicalWidth == current.physicalWidth &&
                    it.physicalHeight == current.physicalHeight) }
            .maxOfOrNull { it.refreshRate } ?: 0f
        (display?.refreshRate ?: 0f) to max
    }.getOrDefault(0f to 0f)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Defensive: edge-to-edge must never take the app down at startup.
        runCatching { enableEdgeToEdge() }
        setContent {
            val vm: AppViewModel = viewModel()
            NovaApp(vm)
        }
    }

    override fun onResume() {
        super.onResume()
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
                    PictureInPictureParams.Builder()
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

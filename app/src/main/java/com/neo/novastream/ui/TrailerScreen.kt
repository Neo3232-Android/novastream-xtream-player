package com.neo.novastream.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import android.os.Build
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TrailerCandidate
import com.neo.novastream.data.TrailerMediaCache
import com.neo.novastream.data.TrailerSearch
import com.neo.novastream.data.TrailerStream

/**
 * In-app official trailer player. Never opens the YouTube app/browser:
 * the trailer plays in Streamora's own Media3 player from a direct
 * stream extracted on-device (InnerTube, probed; Invidious/Piped
 * secondary); only when no direct stream resolves (or every attempt
 * fails/stalls) does it fall back to the youtube-nocookie embed
 * WebView. Landscape and immersive like the main player, with the
 * trailer's real title/channel shown and a "Wrong trailer? Next
 * result" button cycling ranked candidates.
 */
@androidx.media3.common.util.UnstableApi
@Composable
fun TrailerScreen(
    vm: AppViewModel,
    item: StreamItem,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val trailerStateKey = "${item.type}_${item.id}"
    var candidates by remember(trailerStateKey) { mutableStateOf<List<TrailerCandidate>?>(null) }
    var index by remember(trailerStateKey) { mutableIntStateOf(0) }
    // Direct-stream attempts for the current candidate: null while
    // resolving, empty -> WebView fallback.
    var streamAttempts by remember(trailerStateKey) {
        mutableStateOf<List<TrailerStream>?>(null)
    }
    var attemptIndex by remember(trailerStateKey) { mutableIntStateOf(0) }
    var useWebView by remember(trailerStateKey) { mutableStateOf(false) }
    // Position preserved across quality ramp / stall fallback.
    var startPositionMs by remember(trailerStateKey) { mutableLongStateOf(0L) }

    LaunchedEffect(trailerStateKey, item.trailer) {
        candidates = vm.fetchTrailers(item)
        index = 0
    }

    val currentVideoId = candidates?.getOrNull(index)?.videoId
    LaunchedEffect(currentVideoId) {
        streamAttempts = null
        attemptIndex = 0
        useWebView = false
        startPositionMs = 0L
        if (currentVideoId != null) {
            val attempts = TrailerSearch.resolveStream(currentVideoId)
            streamAttempts = attempts
            // v1.2.105: start directly at the best height in the
            // 480..720 ladder in ONE player. The old 480->720
            // mid-play ramp recreated the player (black screen)
            // and threw away the preloaded buffer (720p cache key
            // differed, mid-trailer bytes uncached), then the 6s
            // stall watchdog kept reloading fallbacks.
            attemptIndex = attempts.indices
                .filter { attempts[it].height in 480..720 }
                .maxByOrNull { attempts[it].height } ?: 0
            if (attempts.isEmpty()) useWebView = true
        }
    }

    // Landscape + immersive while the trailer screen is open.
    DisposableEffect(Unit) {
        val activity = context as? Activity
        val previousOrientation = activity?.requestedOrientation
            ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        activity?.requestedOrientation =
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val window = activity?.window
        val controller = window?.let {
            WindowInsetsControllerCompat(it, it.decorView)
        }
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        // Fill into the punch-hole cutout area like the main player,
        // so no black side strip is reserved (v1.2.16).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window?.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        onDispose {
            activity?.requestedOrientation = previousOrientation
            controller?.show(WindowInsetsCompat.Type.systemBars())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window?.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                }
            }
        }
    }
    BackHandler { onBack() }

    val list = candidates.orEmpty()
    val current = list.getOrNull(index)

    // True fullscreen: a decor-not-fitting dialog escapes the
    // Scaffold/system-bar padding of the detail screen (that padding
    // left the purple/black strips in Mohammed's screenshot), and
    // the video zoom-crops to fill every edge — no letterbox bars.
    Dialog(
        onDismissRequest = onBack,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val dialogWindow =
            (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(dialogWindow) {
            val controller = dialogWindow?.let {
                WindowInsetsControllerCompat(it, it.decorView)
            }
            if (dialogWindow != null) {
                WindowCompat.setDecorFitsSystemWindows(dialogWindow, false)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    dialogWindow.attributes = dialogWindow.attributes.apply {
                        layoutInDisplayCutoutMode =
                            WindowManager.LayoutParams
                                .LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
                controller?.systemBarsBehavior =
                    WindowInsetsControllerCompat
                        .BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller?.hide(WindowInsetsCompat.Type.systemBars())
            }
            onDispose {
                controller?.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    // Video fills the WHOLE screen; the header floats over it.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                    )
                )
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .zIndex(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = L10n.t("Back"),
                    tint = Color.White,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    current?.title?.ifBlank { "${item.name} — Official Trailer" }
                        ?: "${item.name} — Official Trailer",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!current?.channel.isNullOrBlank()) {
                    Text(
                        current.channel,
                        color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (list.size > 1) {
                GlassButton(
                    text = L10n.t("Wrong trailer? Next result"),
                    onClick = {
                        index = (index + 1) % list.size
                        vm.cacheTrailerChoice(item, list[index])
                    },
                )
            }
        }

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            when {
                candidates == null -> TrailerLoading(
                    item = item,
                    stage = "Finding the official trailer",
                    detail = "Searching studio channels only",
                )
                current == null -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(L10n.t("No official trailer found for ${item.name}."),
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(L10n.t("It stays in the app — no YouTube app needed."),
                        color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(16.dp))
                    GlassButton(text = L10n.t("Back"), onClick = onBack)
                }
                useWebView -> TrailerWebView(
                    videoId = current.videoId,
                    modifier = Modifier.fillMaxSize(),
                )
                streamAttempts == null -> TrailerLoading(
                    item = item,
                    stage = "Preparing your trailer",
                    detail = current.channel.ifBlank {
                        "Official trailer"
                    },
                )
                else -> {
                    val stream = streamAttempts.orEmpty()
                        .getOrNull(attemptIndex)
                    if (stream == null) {
                        TrailerWebView(
                            videoId = current.videoId,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        TrailerMedia3Player(
                            stream = stream,
                            videoId = current.videoId,
                            startPositionMs = startPositionMs,
                            // No mid-play quality ramp: it
                            // recreated the player, blacked the
                            // screen and discarded the buffer.
                            canRamp = false,
                            modifier = Modifier.fillMaxSize(),
                            onRamp = { positionMs ->
                                // Buffer healthy at 480p: step up
                                // to 720p at the exact position.
                                val target = streamAttempts.orEmpty()
                                    .indexOfFirst {
                                        it.height > stream.height &&
                                            it.height in 481..720
                                    }
                                if (target >= 0) {
                                    startPositionMs = positionMs
                                    attemptIndex = target
                                }
                            },
                            onError = { positionMs ->
                                // Stall/error: next attempt that is
                                // not a step UP in quality (HLS /
                                // muxed / same-or-lower), position
                                // preserved; then WebView fallback.
                                val attempts = streamAttempts.orEmpty()
                                // Playback starts at 720p (index may
                                // not be 0): fallback must search
                                // every other attempt, preferring
                                // the highest lower height, then
                                // HLS/muxed. Never step up.
                                val next = attempts.indices
                                    .filter { it != attemptIndex }
                                    .filter {
                                        attempts[it].height in 480 until
                                            stream.height
                                    }
                                    .maxByOrNull { attempts[it].height }
                                    ?: attempts.indices.firstOrNull {
                                        it != attemptIndex &&
                                            attempts[it].height == 0
                                    }
                                if (next != null) {
                                    startPositionMs = positionMs
                                    attemptIndex = next
                                } else {
                                    useWebView = true
                                }
                            },
                        )
                    }
                }
            }
        }
    }
    }
}


/**
 * Premium trailer loading (v1.2.104): dimmed backdrop art, Nebula
 * glass card, gradient orb + ring, shimmer bar. Replaces the plain
 * spinner on black Mohammed screenshotted.
 */
@Composable
private fun TrailerLoading(
    item: StreamItem,
    stage: String,
    detail: String,
) {
    val transition = rememberInfiniteTransition(label = "trailerLoading")
    val pulseAnim by transition.animateFloat(
        initialValue = 0.82f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(900, easing = LinearEasing),
            RepeatMode.Reverse,
        ),
        label = "orbPulse",
    )
    val shimmerAnim by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(1_300, easing = LinearEasing),
            RepeatMode.Restart,
        ),
        label = "shimmer",
    )
    // Reduce motion: static orb/shimmer (audit2 #45).
    val pulse = if (AnimationPrefs.reduceMotion) 0.92f else pulseAnim
    val shimmer = if (AnimationPrefs.reduceMotion) 0.5f else shimmerAnim
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        // Ambient backdrop art (already cached from the detail
        // page), dimmed under a cinematic gradient.
        val art = item.backdrop.ifBlank { item.icon }
        if (art.isNotBlank()) {
            PosterImage(
                url = art,
                type = item.type,
                title = item.name,
                fallbackArt = item.type !=
                    com.neo.novastream.data.ContentType.LIVE,
                fallbackItem = item,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(0.38f),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.45f),
                            NovaColors.Ink.copy(alpha = 0.92f),
                        )
                    )
                )
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .width(430.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(NovaColors.InkCard.copy(alpha = 0.9f))
                .border(
                    1.dp,
                    Brush.horizontalGradient(
                        listOf(
                            NovaColors.Violet,
                            NovaColors.Magenta,
                            NovaColors.Cyan,
                        )
                    ),
                    RoundedCornerShape(28.dp),
                )
                .padding(horizontal = 28.dp, vertical = 24.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    color = NovaColors.Magenta,
                    trackColor = Color.White.copy(alpha = 0.14f),
                    strokeWidth = 5.dp,
                    modifier = Modifier.size(92.dp),
                )
                Box(
                    modifier = Modifier
                        .size((64 * pulse).dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    NovaColors.Violet,
                                    NovaColors.Magenta,
                                    NovaColors.Cyan,
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(34.dp),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                item.name,
                color = Color.White,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                stage,
                color = NovaColors.Cyan,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            if (detail.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    detail,
                    color = Color.White.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(18.dp))
            // Shimmer progress bar.
            Box(
                modifier = Modifier
                    .width(230.dp)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color.White.copy(alpha = 0.12f)),
            ) {
                Box(
                    modifier = Modifier
                        .offset(x = (shimmer * 230 - 90).dp)
                        .width(90.dp)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    NovaColors.Violet,
                                    NovaColors.Magenta,
                                    NovaColors.Cyan,
                                )
                            )
                        )
                )
            }
        }
    }
}

/**
 * Trailer playback in Streamora's own Media3 player (not the YouTube
 * WebView player): direct extracted stream, adaptive video+audio
 * merged when separate. Any playback error — or buffering that never
 * reaches READY within 8s — reports via [onError] so the caller can
 * try the next attempt / WebView instead of spinning forever.
 */
@androidx.media3.common.util.UnstableApi
@Composable
private fun TrailerMedia3Player(
    stream: TrailerStream,
    videoId: String,
    startPositionMs: Long,
    canRamp: Boolean,
    modifier: Modifier = Modifier,
    onRamp: (Long) -> Unit,
    onError: (Long) -> Unit,
) {
    val context = LocalContext.current
    val player = remember(stream.videoUrl, stream.audioUrl) {
        // Disk segment cache -> 1 MiB chunked ranges -> OkHttp.
        // googlevideo throttles/403s open-ended reads (the
        // mid-trailer rebuffering); chunked bounded ranges serve
        // at full speed and cached segments replay instantly.
        // UA must match the issuing InnerTube client.
        val dataSourceFactory = TrailerMediaCache.factory(
            context,
            stream.userAgent ?: TrailerSearch.FALLBACK_UA,
        )
        // Buffer health: start after 0.5s, then race ahead up to
        // 2 minutes (a whole trailer) so CDN dips never stall;
        // keep 15s behind for instant scrub-back.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(30_000, 120_000, 500, 1_200)
            .setPrioritizeTimeOverSizeThresholds(true)
            .setBackBuffer(15_000, true)
            .build()
        val exoPlayer = ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .build()
        val mediaSource = if (stream.audioUrl != null) {
            val progressive = ProgressiveMediaSource.Factory(dataSourceFactory)
            MergingMediaSource(
                true,
                progressive.createMediaSource(
                    MediaItem.Builder()
                        .setUri(stream.videoUrl)
                        .setCustomCacheKey(
                            TrailerMediaCache.key(videoId, stream, false)
                        )
                        .build()
                ),
                progressive.createMediaSource(
                    MediaItem.Builder()
                        .setUri(stream.audioUrl)
                        .setCustomCacheKey(
                            TrailerMediaCache.key(videoId, stream, true)
                        )
                        .build()
                ),
            )
        } else {
            DefaultMediaSourceFactory(context)
                .setDataSourceFactory(dataSourceFactory)
                .createMediaSource(
                    MediaItem.Builder()
                        .setUri(stream.videoUrl)
                        .setCustomCacheKey(
                            TrailerMediaCache.key(videoId, stream, false)
                        )
                        .apply {
                            stream.mimeType?.let { setMimeType(it) }
                        }
                        .build()
                )
        }
        // 720p max even for adaptive HLS/DASH attempts whose
        // height is unknown at parse time (audit2 #34).
        exoPlayer.trackSelectionParameters =
            androidx.media3.common.TrackSelectionParameters.DEFAULT
                .buildUpon()
                .setMaxVideoSize(Int.MAX_VALUE, 720)
                .build()
        exoPlayer.setMediaSource(mediaSource)
        if (startPositionMs > 0) exoPlayer.seekTo(startPositionMs)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        exoPlayer
    }
    var ready by remember(player) { mutableStateOf(false) }
    var errorReported by remember(player) { mutableStateOf(false) }
    val currentOnError by androidx.compose.runtime.rememberUpdatedState(onError)
    val currentOnRamp by androidx.compose.runtime.rememberUpdatedState(onRamp)
    // Initial-load watchdog + mid-play stall watchdog + 480->720
    // ramp when the buffer is provably healthy.
    LaunchedEffect(player) {
        var bufferingSince = System.currentTimeMillis()
        var ramped = false
        while (true) {
            kotlinx.coroutines.delay(1_000L)
            if (errorReported) break
            val state = player.playbackState
            if (state == Player.STATE_BUFFERING) {
                val limit = if (ready) 20_000L else 12_000L
                if (System.currentTimeMillis() - bufferingSince > limit) {
                    errorReported = true
                    currentOnError(player.currentPosition)
                    break
                }
            } else {
                bufferingSince = System.currentTimeMillis()
            }
            if (!ramped && canRamp && ready &&
                state == Player.STATE_READY && player.isPlaying &&
                player.currentPosition > 6_000L &&
                player.bufferedPosition - player.currentPosition > 25_000L
            ) {
                ramped = true
                currentOnRamp(player.currentPosition)
                break
            }
        }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (!errorReported) {
                    errorReported = true
                    currentOnError(player.currentPosition)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) ready = true
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            PlayerView(ctx).apply {
                this.player = player
                // Fill the whole screen (crop), never letterbox bars.
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                useController = true
                setShowNextButton(false)
                setShowPreviousButton(false)
                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                // Never black on a source swap (fallback): keep
                // the last frame until the new source renders.
                setKeepContentOnPlayerReset(true)
                setKeepScreenOn(true)
                setBackgroundColor(android.graphics.Color.BLACK)
            }
        },
        update = { view ->
            view.player = player
            view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        },
    )
}

@Composable
private fun TrailerWebView(videoId: String, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                setBackgroundColor(android.graphics.Color.BLACK)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.loadWithOverviewMode = false
                settings.useWideViewPort = false
                // Audit F: the JS-enabled trailer WebView is
                // pinned to YouTube embed hosts. No file/content
                // access, no mixed content, and every navigation
                // (main frame and subframes) must pass the
                // TrailerSearch allowlist — a redirecting embed
                // can never wander to an arbitrary site in-app.
                // Subresource loads (googlevideo media etc.) are
                // not navigations and stay untouched.
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.mixedContentMode =
                    WebSettings.MIXED_CONTENT_NEVER_ALLOW
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean = !TrailerSearch.isAllowedWebViewUrl(
                        request?.url?.toString(),
                    )

                    @Deprecated("Legacy WebView callback")
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        url: String?,
                    ): Boolean =
                        !TrailerSearch.isAllowedWebViewUrl(url)
                }
                tag = ""
            }
        },
        update = { webView ->
            if (webView.tag != videoId) {
                webView.tag = videoId
                // Embed URL minted by TrailerSearch (invalid id
                // -> blank, never a hand-built URL).
                val embedUrl = TrailerSearch.webViewEmbedUrl(videoId)
                if (embedUrl.isBlank()) {
                    webView.loadUrl("about:blank")
                } else {
                val html = """
                    <!DOCTYPE html><html><head>
                    <meta name="viewport" content="width=device-width, initial-scale=1">
                    <style>html,body{margin:0;padding:0;background:#000;height:100%;overflow:hidden}
                    iframe{position:absolute;left:50%;top:50%;border:0;
                    width:100vw;height:56.25vw;min-width:177.78vh;min-height:100vh;
                    transform:translate(-50%,-50%)}</style>
                    </head><body>
                    <iframe src="$embedUrl"
                      allow="autoplay; encrypted-media; picture-in-picture; fullscreen"
                      allowfullscreen></iframe>
                    </body></html>
                """.trimIndent()
                webView.loadDataWithBaseURL(
                    "https://www.youtube-nocookie.com",
                    html,
                    "text/html",
                    "UTF-8",
                    null,
                )
                }
            }
        },
        onRelease = { webView ->
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.destroy()
        },
    )
}

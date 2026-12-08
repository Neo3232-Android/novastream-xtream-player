package com.neo.novastream.player

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.util.Rational
import android.os.Build
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.BufferProfile
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.PlayRequest
import com.neo.novastream.ui.AnimationPrefs
import com.neo.novastream.ui.LiveBadge
import com.neo.novastream.ui.NovaColors
import com.neo.novastream.ui.pressBounce
import androidx.compose.foundation.interaction.MutableInteractionSource
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Shared with MainActivity for auto-PiP on leave. */
object PlayerHolder {
    var autoPipEnabled: Boolean = false
    var isPlaying: Boolean = false
}

private fun formatTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@androidx.media3.common.util.UnstableApi
@Composable
fun PlayerScreen(
    request: PlayRequest,
    settings: AppSettings,
    onBack: () -> Unit,
    onPlayRequest: (PlayRequest) -> Unit,
    onZap: (Int) -> Unit,
    onEpisodeNav: (Int) -> Unit,
    onDownload: (PlayRequest) -> Unit,
    onSaveContinue: (positionMs: Long, durationMs: Long) -> Unit,
    onRecordHistory: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? Activity

    val player = remember(request.url) {
        val loadControl = when (settings.bufferProfile) {
            BufferProfile.LOW -> DefaultLoadControl.Builder()
                .setBufferDurationsMs(5_000, 15_000, 1_000, 2_000).build()
            BufferProfile.HIGH -> DefaultLoadControl.Builder()
                .setBufferDurationsMs(30_000, 120_000, 3_000, 6_000).build()
            BufferProfile.DEFAULT -> DefaultLoadControl.Builder()
                .setBufferDurationsMs(15_000, 50_000, 2_500, 5_000).build()
        }
        val dataSourceFactory = OkHttpDataSource.Factory(
            OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build()
        ).setUserAgent(settings.effectiveUserAgent())
        ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(context).setDataSourceFactory(dataSourceFactory)
            )
            .build()
    }

    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var showControls by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    var inPip by remember { mutableStateOf(false) }
    var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    var speed by remember { mutableFloatStateOf(1f) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showAudioDialog by remember { mutableStateOf(false) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showInfoDialog by remember { mutableStateOf(false) }
    var tracks by remember { mutableStateOf<Tracks?>(null) }
    var gestureHint by remember { mutableStateOf<String?>(null) }
    var scrubbing by remember { mutableStateOf(false) }
    var scrubValue by remember { mutableFloatStateOf(0f) }

    val saveContinueState = rememberUpdatedState(onSaveContinue)
    val isLive = request.type == ContentType.LIVE && !request.isCatchup

    BackHandler { onBack() }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                PlayerHolder.isPlaying = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                isBuffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) {
                    durationMs = player.duration.coerceAtLeast(0)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                isBuffering = false
                errorText = "Playback failed. The stream may be offline, " +
                    "or your account may have reached its connection limit."
            }

            override fun onTracksChanged(newTracks: Tracks) {
                tracks = newTracks
            }
        }
        player.addListener(listener)
        val mime = when {
            request.url.contains(".m3u8") -> MimeTypes.APPLICATION_M3U8
            request.url.contains(".mpd") -> MimeTypes.APPLICATION_MPD
            request.url.contains(".ts") -> MimeTypes.VIDEO_MP2T
            else -> null
        }
        val mediaItem = MediaItem.Builder()
            .setUri(request.url)
            .apply { if (mime != null) setMimeType(mime) }
            .build()
        player.setMediaItem(mediaItem)
        player.prepare()
        if (request.resumePositionMs > 0) player.seekTo(request.resumePositionMs)
        player.playWhenReady = true
        onRecordHistory()
        onDispose {
            saveContinueState.value(player.currentPosition, player.duration)
            player.removeListener(listener)
            player.release()
            PlayerHolder.isPlaying = false
            PlayerHolder.autoPipEnabled = false
        }
    }

    // True immersive fullscreen: hide status + navigation bars while the
    // player is open. Swipe from an edge reveals them transiently.
    // Keyed on inPip so entering PiP restores the bars (they must never
    // stay hidden in the main UI) and returning re-hides them; leaving
    // the player disposes the effect and restores everything.
    DisposableEffect(inPip) {
        val window = activity?.window
        if (window == null || inPip) {
            onDispose { }
        } else {
            val controller = WindowInsetsControllerCompat(window, window.decorView)
            val previousCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.attributes.layoutInDisplayCutoutMode
            } else 0
            runCatching {
                WindowCompat.setDecorFitsSystemWindows(window, false)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    window.attributes = window.attributes.apply {
                        layoutInDisplayCutoutMode =
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            }
            onDispose {
                runCatching {
                    controller.show(WindowInsetsCompat.Type.systemBars())
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        window.attributes = window.attributes.apply {
                            layoutInDisplayCutoutMode = previousCutoutMode
                        }
                    }
                }
            }
        }
    }

    // Keep screen on + auto-PiP flags
    DisposableEffect(settings.keepScreenOn, settings.autoPip) {
        PlayerHolder.autoPipEnabled = settings.autoPip
        if (settings.keepScreenOn) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Position polling + periodic continue-watching saves + PiP detection
    LaunchedEffect(player) {
        var tick = 0
        while (true) {
            delay(500)
            tick++
            if (!scrubbing) positionMs = player.currentPosition.coerceAtLeast(0)
            durationMs = player.duration.coerceAtLeast(0)
            inPip = activity?.isInPictureInPictureMode == true
            if (tick % 10 == 0) {
                saveContinueState.value(player.currentPosition, player.duration)
            }
        }
    }

    // Auto-PiP: register params ahead of leaving (Android 12+ auto-enter).
    LaunchedEffect(isPlaying, settings.autoPip, tracks) {
        val act = activity ?: return@LaunchedEffect
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            val vf = player.videoFormat
            val ratio = if (vf != null && vf.width > 0 && vf.height > 0) {
                Rational(vf.width, vf.height)
            } else Rational(16, 9)
            runCatching {
                act.setPictureInPictureParams(
                    PictureInPictureParams.Builder()
                        .setAspectRatio(ratio)
                        .setAutoEnterEnabled(settings.autoPip && isPlaying)
                        .build()
                )
            }
        }
    }

    // Auto-hide controls
    LaunchedEffect(showControls, isPlaying, locked) {
        if (showControls && isPlaying && !locked) {
            delay(3500)
            showControls = false
        }
    }
    LaunchedEffect(gestureHint) {
        if (gestureHint != null) {
            delay(900)
            gestureHint = null
        }
    }

    val audioManager = remember {
        context.getSystemService(android.content.Context.AUDIO_SERVICE) as AudioManager
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    setKeepScreenOn(settings.keepScreenOn)
                }
            },
            update = { view ->
                view.player = player
                view.resizeMode = resizeMode
            },
            modifier = Modifier.fillMaxSize(),
        )

        // Gesture layer
        if (!inPip) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(locked) {
                        detectTapGestures(
                            onTap = { if (!locked) showControls = !showControls },
                            onDoubleTap = { offset ->
                                if (locked || isLive) return@detectTapGestures
                                if (offset.x < size.width / 2) {
                                    player.seekTo((player.currentPosition - 10_000).coerceAtLeast(0))
                                    gestureHint = "-10s"
                                } else {
                                    player.seekTo(player.currentPosition + 10_000)
                                    gestureHint = "+10s"
                                }
                            },
                        )
                    }
                    .pointerInput(locked) {
                        var leftSide = true
                        detectVerticalDragGestures(
                            onDragStart = { offset -> leftSide = offset.x < size.width / 2 },
                            onVerticalDrag = { change, dragAmount ->
                                if (locked) return@detectVerticalDragGestures
                                change.consume()
                                val fraction = -dragAmount / size.height.toFloat()
                                if (leftSide) {
                                    val window = activity?.window ?: return@detectVerticalDragGestures
                                    val attrs = window.attributes
                                    val current = if (attrs.screenBrightness < 0) 0.5f
                                    else attrs.screenBrightness
                                    val next = (current + fraction).coerceIn(0.01f, 1f)
                                    attrs.screenBrightness = next
                                    window.attributes = attrs
                                    gestureHint = "Brightness ${(next * 100).toInt()}%"
                                } else {
                                    val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                    val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                    val next = (current + (fraction * max * 2).toInt())
                                        .coerceIn(0, max)
                                    audioManager.setStreamVolume(
                                        AudioManager.STREAM_MUSIC, next, 0
                                    )
                                    gestureHint = "Volume ${(next * 100 / max.coerceAtLeast(1))}%"
                                }
                            },
                        )
                    }
            )
        }

        if (isBuffering && errorText == null) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = NovaColors.Magenta,
            )
        }

        gestureHint?.let { hint ->
            Surface(
                modifier = Modifier.align(Alignment.Center),
                shape = RoundedCornerShape(12.dp),
                color = Color.Black.copy(alpha = 0.65f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (hint.startsWith("Brightness")) {
                        Icon(Icons.Filled.BrightnessHigh, null, tint = Color.White)
                        Spacer(Modifier.width(8.dp))
                    } else if (hint.startsWith("Volume")) {
                        Icon(Icons.Filled.VolumeUp, null, tint = Color.White)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(hint, color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }

        errorText?.let { msg ->
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(msg, color = Color.White)
                Spacer(Modifier.height(12.dp))
                Row {
                    TextButton(onClick = {
                        errorText = null
                        player.prepare()
                        player.play()
                    }) { Text("Retry") }
                    TextButton(onClick = onBack) { Text("Back") }
                }
            }
        }

        if (locked && !inPip) {
            IconButton(
                onClick = { locked = false; showControls = true },
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(8.dp)
                    .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(50)),
            ) {
                Icon(Icons.Filled.Lock, contentDescription = "Unlock controls", tint = Color.White)
            }
        }

        AnimatedVisibility(
            visible = showControls && !locked && !inPip,
            enter = fadeIn(AnimationPrefs.springSpec()) +
                slideInVertically(AnimationPrefs.springSpec()) { it / 12 },
            exit = fadeOut(AnimationPrefs.springSpec()) +
                slideOutVertically(AnimationPrefs.springSpec()) { it / 12 },
            modifier = Modifier.fillMaxSize(),
        ) {
          Box(modifier = Modifier.fillMaxSize()) {
            // Top bar
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                        )
                    )
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back", tint = Color.White,
                    )
                }
                Text(
                    request.title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (isLive) {
                    LiveBadge()
                    Spacer(Modifier.width(4.dp))
                }
                IconButton(onClick = { showInfoDialog = true }) {
                    Icon(Icons.Filled.Info, "Stream info", tint = Color.White)
                }
                IconButton(onClick = {
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(Uri.parse(request.url), "video/*")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching { context.startActivity(intent) }
                }) {
                    Icon(Icons.Filled.OpenInNew, "External player", tint = Color.White)
                }
                if (!isLive) {
                    IconButton(onClick = { onDownload(request) }) {
                        Icon(Icons.Filled.Download, "Download", tint = Color.White)
                    }
                }
                IconButton(onClick = {
                    val params = PictureInPictureParams.Builder()
                        .setAspectRatio(Rational(16, 9))
                        .build()
                    runCatching { activity?.enterPictureInPictureMode(params) }
                }) {
                    Icon(Icons.Filled.PictureInPictureAlt, "Picture in picture", tint = Color.White)
                }
                IconButton(onClick = { locked = true; showControls = false }) {
                    Icon(Icons.Filled.LockOpen, "Lock controls", tint = Color.White)
                }
            }

            // Center controls
            Row(
                modifier = Modifier.align(Alignment.Center),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (request.episodes.isNotEmpty()) {
                    IconButton(
                        onClick = { onEpisodeNav(-1) },
                        enabled = request.episodeIndex > 0,
                        modifier = Modifier.size(56.dp),
                    ) {
                        Icon(
                            Icons.Filled.SkipPrevious, "Previous episode",
                            tint = Color.White, modifier = Modifier.size(40.dp),
                        )
                    }
                }
                if (!isLive) {
                    IconButton(
                        onClick = {
                            player.seekTo((player.currentPosition - 10_000).coerceAtLeast(0))
                        },
                        modifier = Modifier.size(56.dp),
                    ) {
                        Icon(
                            Icons.Filled.Replay10, "Back 10 seconds",
                            tint = Color.White, modifier = Modifier.size(40.dp),
                        )
                    }
                }
                val playInteraction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .size(80.dp)
                        .pressBounce(playInteraction, 0.9f)
                        .shadow(18.dp, CircleShape, clip = false)
                        .clip(CircleShape)
                        .background(NovaColors.accentGradientDiagonal)
                        .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                        .clickable(interactionSource = playInteraction, indication = null) {
                            if (player.isPlaying) player.pause() else player.play()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = Color.White,
                        modifier = Modifier.size(44.dp),
                    )
                }
                if (!isLive) {
                    IconButton(
                        onClick = { player.seekTo(player.currentPosition + 10_000) },
                        modifier = Modifier.size(56.dp),
                    ) {
                        Icon(
                            Icons.Filled.Forward10, "Forward 10 seconds",
                            tint = Color.White, modifier = Modifier.size(40.dp),
                        )
                    }
                }
                if (request.episodes.isNotEmpty()) {
                    IconButton(
                        onClick = { onEpisodeNav(1) },
                        enabled = request.episodeIndex in 0 until request.episodes.lastIndex,
                        modifier = Modifier.size(56.dp),
                    ) {
                        Icon(
                            Icons.Filled.SkipNext, "Next episode",
                            tint = Color.White, modifier = Modifier.size(40.dp),
                        )
                    }
                }
            }

            // Channel zap (live)
            if (request.liveSiblings.size > 1) {
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 8.dp),
                ) {
                    IconButton(
                        onClick = { onZap(1) },
                        modifier = Modifier.background(
                            Color.Black.copy(alpha = 0.5f), RoundedCornerShape(50)
                        ),
                    ) {
                        Icon(Icons.Filled.KeyboardArrowUp, "Next channel", tint = Color.White)
                    }
                    Spacer(Modifier.height(12.dp))
                    IconButton(
                        onClick = { onZap(-1) },
                        modifier = Modifier.background(
                            Color.Black.copy(alpha = 0.5f), RoundedCornerShape(50)
                        ),
                    ) {
                        Icon(Icons.Filled.KeyboardArrowDown, "Previous channel", tint = Color.White)
                    }
                }
            }

            // Bottom bar
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))
                        )
                    )
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                if (!isLive && durationMs > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(formatTime(positionMs), color = Color.White)
                        Slider(
                            value = if (scrubbing) scrubValue
                            else positionMs.toFloat() / durationMs.toFloat(),
                            onValueChange = {
                                scrubbing = true
                                scrubValue = it
                            },
                            onValueChangeFinished = {
                                player.seekTo((scrubValue * durationMs).toLong())
                                scrubbing = false
                            },
                            modifier = Modifier.weight(1f),
                            colors = androidx.compose.material3.SliderDefaults.colors(
                                thumbColor = NovaColors.Magenta,
                                activeTrackColor = NovaColors.Magenta,
                                inactiveTrackColor = Color.White.copy(alpha = 0.3f),
                            ),
                        )
                        Text(formatTime(durationMs), color = Color.White)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { showSpeedDialog = true }) {
                        Icon(Icons.Filled.Speed, null, tint = Color.White)
                        Spacer(Modifier.width(4.dp))
                        Text("${speed}x", color = Color.White)
                    }
                    IconButton(onClick = {
                        resizeMode = when (resizeMode) {
                            AspectRatioFrameLayout.RESIZE_MODE_FIT ->
                                AspectRatioFrameLayout.RESIZE_MODE_FILL
                            AspectRatioFrameLayout.RESIZE_MODE_FILL ->
                                AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                        }
                        gestureHint = when (resizeMode) {
                            AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Fill"
                            AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Zoom"
                            else -> "Fit"
                        }
                    }) {
                        Icon(Icons.Filled.AspectRatio, "Aspect ratio", tint = Color.White)
                    }
                    IconButton(onClick = { showAudioDialog = true }) {
                        Icon(Icons.Filled.Audiotrack, "Audio tracks", tint = Color.White)
                    }
                    IconButton(onClick = { showSubtitleDialog = true }) {
                        Icon(Icons.Filled.Subtitles, "Subtitles", tint = Color.White)
                    }
                }
            }
          }
        }
    }

    if (showSpeedDialog) {
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            title = { Text("Playback speed") },
            text = {
                Column {
                    listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { s ->
                        TextButton(onClick = {
                            speed = s
                            player.setPlaybackSpeed(s)
                            showSpeedDialog = false
                        }) {
                            Text(
                                "${s}x" + if (s == speed) "  ✓" else "",
                                fontWeight = if (s == speed) FontWeight.Bold else FontWeight.Normal,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSpeedDialog = false }) { Text("Close") }
            },
        )
    }

    if (showAudioDialog || showSubtitleDialog) {
        val trackType = if (showAudioDialog) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT
        val groups = tracks?.groups?.filter { it.type == trackType } ?: emptyList()
        AlertDialog(
            onDismissRequest = { showAudioDialog = false; showSubtitleDialog = false },
            title = { Text(if (showAudioDialog) "Audio track" else "Subtitles") },
            text = {
                Column {
                    if (!showAudioDialog) {
                        TextButton(onClick = {
                            player.trackSelectionParameters = player.trackSelectionParameters
                                .buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                .build()
                            showSubtitleDialog = false
                        }) { Text("Off") }
                    }
                    if (groups.isEmpty()) {
                        Text(
                            "No ${if (showAudioDialog) "audio" else "subtitle"} tracks in this stream.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    groups.forEach { group ->
                        for (i in 0 until group.length) {
                            val format = group.getTrackFormat(i)
                            val label = listOfNotNull(
                                format.label,
                                format.language,
                                format.codecs,
                            ).joinToString(" · ").ifBlank { "Track ${i + 1}" }
                            TextButton(onClick = {
                                player.trackSelectionParameters = player.trackSelectionParameters
                                    .buildUpon()
                                    .setTrackTypeDisabled(trackType, false)
                                    .setOverrideForType(
                                        TrackSelectionOverride(group.mediaTrackGroup, i)
                                    )
                                    .build()
                                showAudioDialog = false
                                showSubtitleDialog = false
                            }) {
                                Text(label + if (group.isTrackSelected(i)) "  ✓" else "")
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showAudioDialog = false; showSubtitleDialog = false
                }) { Text("Close") }
            },
        )
    }

    if (showInfoDialog) {
        val vf = player.videoFormat
        val af = player.audioFormat
        AlertDialog(
            onDismissRequest = { showInfoDialog = false },
            title = { Text("Stream info") },
            text = {
                Column {
                    Text("Title: ${request.title}")
                    if (vf != null) {
                        Text("Video: ${vf.width}×${vf.height}" +
                            (if (vf.frameRate > 0) " @ ${vf.frameRate} fps" else ""))
                        if (vf.bitrate > 0) Text("Video bitrate: ${vf.bitrate / 1000} kbps")
                        vf.codecs?.let { Text("Video codec: $it") }
                    } else {
                        Text("Video: not available yet")
                    }
                    if (af != null) {
                        Text("Audio: ${af.sampleRate} Hz, ${af.channelCount} ch")
                        if (af.bitrate > 0) Text("Audio bitrate: ${af.bitrate / 1000} kbps")
                        af.codecs?.let { Text("Audio codec: $it") }
                    }
                    Text("Buffered: ${player.bufferedPercentage}%")
                    Text("Speed: ${speed}x")
                }
            },
            confirmButton = {
                TextButton(onClick = { showInfoDialog = false }) { Text("Close") }
            },
        )
    }
}

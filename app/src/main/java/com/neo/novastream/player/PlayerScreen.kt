package com.neo.novastream.player

import android.app.Activity
import android.app.PictureInPictureParams
import android.app.PendingIntent
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.graphics.drawable.Icon as AndroidIcon
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.util.Rational
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.neo.novastream.R
import androidx.compose.ui.res.stringResource
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.Category
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.EpgProgram
import com.neo.novastream.data.PlayRequest
import com.neo.novastream.data.EpisodeSegments
import com.neo.novastream.data.ImdbRatings
import com.neo.novastream.data.MediumLater
import com.neo.novastream.data.PlaybackMediaCache
import com.neo.novastream.data.PlaybackNet
import com.neo.novastream.data.PlaybackTuning
import com.neo.novastream.data.SkipSegments
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.SubtitleSearch
import com.neo.novastream.data.WatchTogether
import com.neo.novastream.data.WatchTogetherSession
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.text.TextRenderer
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import com.neo.novastream.ui.AnimationPrefs
import com.neo.novastream.ui.RefreshRate
import com.neo.novastream.ui.GlassCard
import com.neo.novastream.ui.GlassIconButton
import com.neo.novastream.ui.GradientButton
import com.neo.novastream.ui.LiveBadge
import com.neo.novastream.ui.NovaChip
import com.neo.novastream.ui.NovaSlider
import com.neo.novastream.ui.SubtitleStylePreview
import com.neo.novastream.ui.subtitleComposeColor
import com.neo.novastream.ui.NovaLogo
import com.neo.novastream.ui.PosterImage
import com.neo.novastream.ui.NovaColors
import com.neo.novastream.ui.popEntrance
import com.neo.novastream.ui.pressBounce
import androidx.compose.foundation.interaction.MutableInteractionSource
import kotlinx.coroutines.delay

/**
 * Shared with MainActivity for auto-PiP on leave. [playerActive] is true
 * only while PlayerScreen is composed; it is reset on dispose so PiP can
 * never trigger from browse/home/settings or after exiting the player.
 */
object PlayerHolder {
    var playerActive: Boolean = false
    var autoPipEnabled: Boolean = false
    var isPlaying: Boolean = false
    /** Latest PiP params incl. remote actions (play/pause, ±10s),
     *  so MainActivity's leave-hint PiP keeps the actions. */
    var pipParams: PictureInPictureParams? = null

    fun reset() {
        playerActive = false
        autoPipEnabled = false
        isPlaying = false
        pipParams = null
    }
}

/** Broadcast action for PiP remote actions. */
const val PIP_ACTION = "com.neo.novastream.PIP_ACTION"
const val PIP_EXTRA = "pip_control"

/** PiP remote actions: -10s / play-pause / +10s (seek hidden live). */
private fun pipRemoteActions(
    context: Context,
    isPlaying: Boolean,
    isLive: Boolean,
): List<RemoteAction> {
    fun action(code: Int, iconRes: Int, title: String): RemoteAction {
        val intent = Intent(PIP_ACTION).apply {
            setPackage(context.packageName)
            putExtra(PIP_EXTRA, code)
        }
        val pending = PendingIntent.getBroadcast(
            context, code, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
        return RemoteAction(
            AndroidIcon.createWithResource(context, iconRes),
            title, title, pending,
        )
    }
    val actions = ArrayList<RemoteAction>()
    if (!isLive) {
        actions += action(
            1, android.R.drawable.ic_media_rew, "Back 10 seconds",
        )
    }
    actions += if (isPlaying) {
        action(2, android.R.drawable.ic_media_pause, "Pause")
    } else {
        action(2, android.R.drawable.ic_media_play, "Play")
    }
    if (!isLive) {
        actions += action(
            3, android.R.drawable.ic_media_ff, "Forward 10 seconds",
        )
    }
    return actions
}

/** PiP aspect ratio clamped to Android's allowed range. */
@androidx.media3.common.util.UnstableApi
private fun pipAspectRatio(player: ExoPlayer): Rational {
    val vf = player.videoFormat
    val ratio = if (vf != null && vf.width > 0 && vf.height > 0) {
        (vf.width.toFloat() / vf.height.toFloat()).coerceIn(0.42f, 2.39f)
    } else 16f / 9f
    return Rational((ratio * 1000).toInt().coerceAtLeast(1), 1000)
}

private fun Activity.clearAutoPipParams() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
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

private fun formatTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/**
 * Center transport row placement + fade (v1.2.160 root fix for
 * the landscape half-cut row Mohammed reported three times).
 *
 * The row used to be:
 *   Modifier.graphicsLayer { alpha = centerZone }
 *       .align(Center).offset(y = -36.dp)   // landscape
 * Modifier.offset shifts the CONTENT inside the layout bounds
 * the parent measured, while the alpha graphicsLayer wraps
 * those un-offset bounds. While alpha < 1 the layer is an
 * offscreen buffer clipped to its bounds, so everything above
 * the un-offset top edge was sliced off by a hard horizontal
 * line: landscape offset -36dp on a 72dp play button = exactly
 * the top half missing for the ~0.3s of every controls fade
 * (rotation, tap-to-show), whole again at alpha = 1 when the
 * layer drops. Top/bottom/side zones never had an offset after
 * their layer, which is why only the center row sliced.
 *
 * Fix: the shift is the layer's own translationY. A layer
 * translation moves the whole layer (bounds included), so
 * nothing can clip, at any alpha, in either orientation.
 * Internal so the instrumented regression test renders this
 * exact modifier mid-fade in landscape and asserts the top
 * half of the button is drawn.
 */
internal fun Modifier.playerCenterControls(
    landscape: Boolean,
    alpha: Float,
): Modifier = graphicsLayer {
    this.alpha = alpha
    translationY =
        CatalogQuery.playerCenterOffsetDp(landscape).dp.toPx()
}

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class)
@Composable
fun PlayerScreen(
    request: PlayRequest,
    settings: AppSettings,
    /**
     * Hosted player reused across zap/episode/title changes
     * (structural phase). Null = legacy self-owned player
     * created and released by this screen.
     */
    playerHost: PlayerHost<ExoPlayer>? = null,
    onBack: () -> Unit,
    onPlayRequest: (PlayRequest) -> Unit,
    onZap: (Int) -> Unit,
    onZapIndex: (Int) -> Unit = {},
    onLastChannel: () -> Unit = {},
    onEpisodeNav: (Int) -> Unit,
    onDownload: (PlayRequest) -> Unit,
    onSaveContinue: (positionMs: Long, durationMs: Long) -> Unit,
    onRecordHistory: () -> Unit,
    onFetchEpg: suspend (String) -> List<EpgProgram> = { emptyList() },
    /**
     * Watch Together guest auto-switch resolver: given the host's
     * new identity + position, returns a request for the same
     * title/episode from THIS device's own catalog/account, or
     * null when it cannot be matched safely.
     */
    onWatchTogetherSwitch: suspend (
        WatchTogether.Identity, PlayRequest, Long,
    ) -> PlayRequest? = { _, _, _ -> null },
    // ---- Batch B: channel drawer / catch-up / opt-ins ----
    /** Visibility-filtered live channels for the drawer. */
    liveChannels: List<StreamItem> = emptyList(),
    liveCategories: List<Category> = emptyList(),
    favoriteLiveIds: Set<String> = emptySet(),
    recentLiveIds: List<String> = emptyList(),
    onSelectChannel: (StreamItem) -> Unit = {},
    onToggleFavoriteChannel: (StreamItem) -> Unit = {},
    onFetchFullEpg: suspend (String) -> List<EpgProgram> = {
        emptyList()
    },
    /** True when the catch-up request was created + started. */
    onCatchupProgram: (StreamItem, EpgProgram) -> Boolean =
        { _, _ -> false },
    onStartOver: (StreamItem, List<EpgProgram>) -> Boolean =
        { _, _ -> false },
    onGoLive: () -> Boolean = { false },
    onToggleBackgroundAudio: (Boolean) -> Unit = {},
    onToggleDlnaArabicSubtitles: (Boolean) -> Unit = {},
    /** Persist EQ preset + dialogue boost to settings. */
    onPersistAudio: (eqPreset: String, dialogueBoost: Boolean) -> Unit =
        { _, _ -> },
    /** Persist subtitle look (size/colour/background/bold/outline). */
    onPersistSubtitleStyle: (
        sizeSp: Int, color: String, background: Boolean,
        bold: Boolean, outline: Boolean,
    ) -> Unit = { _, _, _, _, _ -> },
) {
    val context = LocalContext.current
    val activity = context as? Activity

    // Episode-transition session (backlog D): PlayerScreen is
    // keyed by url+title in Screens, so next/previous/auto-next
    // recomposes from scratch. Speed, aspect, subtitle size/
    // delay/language and chosen audio/subtitle tracks restore
    // from PlayerSession for the same series/title instead of
    // resetting. Different title = settings defaults again.
    // Computed before the player so a non-zero subtitle delay
    // can install its renderer at construction (Batch A).
    val sessionScope = PlayerSession.scopeKey(
        request.seriesId, request.itemId, request.title,
        request.type.name,
    )
    val session = remember(request.url) { PlayerSession.forScope(sessionScope) }
    fun saveSession(transform: (PlayerSessionState) -> PlayerSessionState) {
        PlayerSession.update(sessionScope, transform)
    }
    // Subtitle delay (Batch A): state lives before the player so
    // crossing zero rebuilds with/without DelayedTextRenderer,
    // exactly like the audio-delay processor below. At 0 no delay
    // wrapper is installed; MediaCodec remains first and FFmpeg
    // is only the unsupported-audio fallback.
    var subtitleDelayMs by remember(request.url) {
        mutableLongStateOf(
            PlaybackRecovery.clampSubtitleDelay(session.subtitleDelayMs)
        )
    }
    var useSubtitleDelayRenderer by remember(request.url) {
        mutableStateOf(subtitleDelayMs != 0L)
    }
    // Host-scoped when hosted: the DelayedTextRenderer captured
    // this instance at build time, so a reused player must keep
    // reading the SAME holder while per-title delay values are
    // written into it (below + setSubtitleDelay).
    val localSubtitleDelayHolder = remember {
        SubtitleDelayHolder(subtitleDelayMs)
    }
    val subtitleDelayHolder =
        playerHost?.subtitleDelayHolder ?: localSubtitleDelayHolder

    // One player instance reused across titles/zaps (released only when
    // the player screen leaves) + shared pooled HTTP client, so starting
    // the next title skips player/connection cold-start.
    // Keyed by buffer profile + user agent (v1.2.62): changing either
    // setting rebuilds the player with the new LoadControl / UA instead
    // of silently reusing the first-composition values. Old player is
    // released by DisposableEffect(player) below.
    // Audio delay (v1.2.63) persisted per title. v1.2.64 regression
    // fix: the delay processor is ONLY in the audio chain when the
    // user actually set a non-zero delay for this title. At the
    // default 0 ms the player is built exactly as v1.2.62 (stock
    // renderers factory, no custom audio sink), so normal playback
    // can never be broken by the new feature when it is unused.
    val delayPrefsEarly = remember {
        context.getSharedPreferences(
            "player_sync", android.content.Context.MODE_PRIVATE,
        )
    }
    val delayKeyEarly = "audio_delay_" + request.type + "_" +
        request.itemId.ifBlank { request.title }
    var useDelayProcessor by remember(request.url) {
        mutableStateOf(delayPrefsEarly.getLong(delayKeyEarly, 0L) != 0L)
    }
    // FFmpeg fallback safety valve: a decoder-init/decode error
    // rebuilds once with extension renderers OFF at the same
    // position instead of looping recovery on a broken codec.
    var useFfmpegFallback by remember(request.url) {
        mutableStateOf(true)
    }
    var decoderErrorCount by remember(request.url) {
        mutableStateOf(0)
    }
    // Position to restore when the player rebuilds (delay toggled
    // on/off, or automatic fallback after an audio-chain error).
    var rebuildResumeMs by remember(request.url) { mutableLongStateOf(-1L) }
    // Host-scoped when hosted for the same reason as the
    // subtitle holder: the audio sink captured this instance.
    // Per-title delay is written in LaunchedEffect(request.url).
    val localAudioDelayProcessor = remember(useDelayProcessor) {
        // Seed from prefs so first enabling from 0 applies the delay
        // on the NEW processor, not only the discarded old one.
        AudioDelayProcessor().apply {
            delayMs = delayPrefsEarly.getLong(delayKeyEarly, 0L)
        }
    }
    val audioDelayProcessor =
        playerHost?.audioDelayProcessor ?: localAudioDelayProcessor
    val player = remember(
        settings.bufferProfile, settings.effectiveUserAgent(),
        useDelayProcessor, useSubtitleDelayRenderer,
        useFfmpegFallback, request.httpHeaders,
        settings.backgroundAudio, request.type, request.isCatchup,
    ) {
        // Host reuse: identical construction config returns the
        // SAME player across zap/episode (no codec/session cold
        // start); any config change releases and rebuilds.
        val hostConfig = PlayerHostConfig(
            bufferProfile = settings.bufferProfile,
            userAgent = settings.effectiveUserAgent(),
            httpHeaders = request.httpHeaders,
            backgroundAudio = settings.backgroundAudio,
            useDelayProcessor = useDelayProcessor,
            useSubtitleDelayRenderer = useSubtitleDelayRenderer,
            useFfmpegFallback = useFfmpegFallback,
            // VOD/episode/catch-up ranges are cached on disk so
            // seeks and recovery reloads reuse fetched bytes
            // instead of reopening the max-1 connection. Live
            // never caches (stale segments, live-edge damage).
            usePlaybackCache =
                (request.type != ContentType.LIVE ||
                    request.isCatchup) &&
                    PlaybackTuning.mimeTypeFor(request.url) !in
                    setOf(
                        "application/x-mpegURL",
                        "application/dash+xml",
                    ),
        )
        fun createPlayer(): ExoPlayer {
        val tuning = PlaybackTuning.forProfile(settings.bufferProfile)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                tuning.minBufferMs, tuning.maxBufferMs,
                tuning.bufferForPlaybackMs,
                tuning.bufferForPlaybackAfterRebufferMs,
            )
            // Byte cap is a ceiling on low-memory devices;
            // capable devices buffer by time (deep ahead =
            // seeks land in-buffer and feel instant).
            .setTargetBufferBytes(tuning.targetBufferBytes)
            .setPrioritizeTimeOverSizeThresholds(
                PlaybackTuning.prioritizeTimeOverSize()
            )
            // Retain behind the playhead so -10s/seek-back does
            // not refetch and rebuffer on a slow server.
            .setBackBuffer(tuning.backBufferMs, true)
            .build()
        // DefaultDataSource routes file:// / content:// (downloaded
        // episodes, played offline) to the local file and http(s) to
        // OkHttp. OkHttp alone cannot open file:// — downloaded titles
        // failed with the generic stream-offline error even online.
        val httpFactory = OkHttpDataSource.Factory(PlaybackNet.client)
            .setUserAgent(settings.effectiveUserAgent())
            // M3U per-stream headers (empty for Xtream: default
            // playback construction unchanged).
            .apply {
                if (request.httpHeaders.isNotEmpty()) {
                    setDefaultRequestProperties(request.httpHeaders)
                }
            }
        val dataSourceFactory = DefaultDataSource.Factory(
            context,
            if (hostConfig.usePlaybackCache) {
                PlaybackMediaCache.factory(context, httpFactory)
            } else {
                httpFactory
            },
        )
        // Always install our renderers factory so the FFmpeg
        // audio extension can rescue copies whose only audio
        // codec MediaCodec cannot decode (Breaking Bad: AC-3 /
        // E-AC-3 / DTS / TrueHD-class tracks). Mode ON indexes
        // FFmpeg AFTER MediaCodec: supported AAC/MP3/etc. keep
        // hardware/platform decoding exactly as before, and
        // FFmpeg only takes tracks reported unsupported. PREFER
        // would software-decode everything and hurt battery.
        // The shared AudioSink means audio delay/EQ still apply
        // to FFmpeg-decoded PCM; subtitle delay wrapping is
        // unchanged. Decoder errors flip useFfmpegFallback off
        // and rebuild once without extension renderers.
        val renderersFactory =
            object : DefaultRenderersFactory(context) {
                override fun buildAudioSink(
                    context: android.content.Context,
                    enableFloatOutput: Boolean,
                    enableAudioTrackPlaybackParams: Boolean,
                ): AudioSink {
                    if (!useDelayProcessor) {
                        // No delay: stock audio sink, exactly as
                        // the default path has always used.
                        return super.buildAudioSink(
                            context, enableFloatOutput,
                            enableAudioTrackPlaybackParams,
                        ) ?: DefaultAudioSink.Builder(context).build()
                    }
                    return DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(enableFloatOutput)
                        .setEnableAudioTrackPlaybackParams(
                            enableAudioTrackPlaybackParams
                        )
                        .setAudioProcessors(
                            arrayOf(audioDelayProcessor)
                        )
                        .build()
                }

                override fun buildTextRenderers(
                    context: android.content.Context,
                    output: TextOutput,
                    outputLooper: android.os.Looper,
                    extensionRendererMode: Int,
                    out: ArrayList<Renderer>,
                ) {
                    super.buildTextRenderers(
                        context, output, outputLooper,
                        extensionRendererMode, out,
                    )
                    if (useSubtitleDelayRenderer) {
                        // Wrap the stock text renderer so cue
                        // timing shifts by the user's delay
                        // (embedded + downloaded subtitles).
                        for (i in out.indices) {
                            val renderer = out[i]
                            if (renderer is TextRenderer) {
                                out[i] = DelayedTextRenderer(
                                    renderer, subtitleDelayHolder,
                                )
                            }
                        }
                    }
                }
            }.apply {
                // Decoder fallback: if the preferred MediaCodec
                // decoder fails init/query, try the next decoder
                // for the format instead of erroring the title.
                setEnableDecoderFallback(true)
                setExtensionRendererMode(
                    if (useFfmpegFallback) {
                        DefaultRenderersFactory
                            .EXTENSION_RENDERER_MODE_ON
                    } else {
                        DefaultRenderersFactory
                            .EXTENSION_RENDERER_MODE_OFF
                    }
                )
            }
        val builder = ExoPlayer.Builder(context, renderersFactory)
        return builder
            .setLoadControl(loadControl)
            // Sync-tolerant VOD seeks: exact seeks in MKV/MP4
            // force the extractor to hunt the precise frame
            // over a fresh range request, which is where
            // forward-a-few-seconds stalls came from. A 2s
            // tolerance lets it land on the nearby keyframe
            // from data it already has. Live keeps exact
            // (live-edge) behaviour.
            .apply {
                if (hostConfig.usePlaybackCache) {
                    setSeekParameters(
                        SeekParameters(2_000_000L, 2_000_000L)
                    )
                }
            }
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(context).setDataSourceFactory(dataSourceFactory)
            )
            .apply {
                // Always: calls/other apps must not overlap,
                // headphone unplug must not blast the speaker,
                // and long/PiP playback needs network wake.
                // Background-audio setting only adds its service.
                run {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(C.USAGE_MEDIA)
                            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                            .build(),
                        true,
                    )
                    setHandleAudioBecomingNoisy(true)
                    setWakeMode(C.WAKE_MODE_NETWORK)
                }
            }
            .build()
        }
        playerHost?.obtain(hostConfig) { createPlayer() }
            ?: createPlayer()
    }

    var isPlaying by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(true) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var showControls by remember { mutableStateOf(true) }
    // v1.2.102: when controls last appeared. The center play/pause
    // button sits exactly where a tap-to-show/hide-controls lands,
    // and AnimatedVisibility keeps it hit-testable while fading
    // out — so a middle tap meant to toggle controls randomly
    // paused playback. Transport clicks are ignored for a short
    // window after controls appear and whenever they are hiding.
    var controlsShownAtMs by remember { mutableLongStateOf(0L) }
    fun transportClickAllowed(): Boolean =
        showControls &&
            android.os.SystemClock.uptimeMillis() - controlsShownAtMs > 450L
    var locked by remember { mutableStateOf(false) }
    var inPip by remember { mutableStateOf(false) }
    var resizeMode by remember { mutableIntStateOf(session.resizeMode) }
    // Held so Screenshot can capture the video surface alone (v1.2.99).
    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }
    var speed by remember { mutableFloatStateOf(session.speed) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showAudioDialog by remember { mutableStateOf(false) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showInfoDialog by remember { mutableStateOf(false) }
    var tracks by remember { mutableStateOf<Tracks?>(null) }
    var gestureHint by remember { mutableStateOf<String?>(null) }
    // Swipe brightness/volume indicator (v1.2.10): dedicated state so
    // drag events never restart a hint timer or flicker a center pill.
    var swipeKind by remember { mutableStateOf<String?>(null) } // "brightness"|"volume"
    var swipeFraction by remember { mutableFloatStateOf(0f) }
    var swipeActive by remember { mutableStateOf(false) }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    var showMoreDialog by remember { mutableStateOf(false) }
    var showKeypad by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var showEqDialog by remember { mutableStateOf(false) }
    var sleepEndsAt by remember { mutableLongStateOf(0L) }
    var statsOn by remember { mutableStateOf(settings.statsOverlay) }
    var autoNextCountdown by remember { mutableIntStateOf(-1) }
    var eqPreset by remember { mutableStateOf(settings.eqPreset) }
    var dialogueBoost by remember {
        mutableStateOf(settings.dialogueBoost)
    }
    var loudness by remember {
        mutableStateOf<android.media.audiofx.LoudnessEnhancer?>(null)
    }
    var sleepAtEpisodeEnd by remember { mutableStateOf(false) }
    var showQualityDialog by remember { mutableStateOf(false) }
    var pinchZoom by remember { mutableFloatStateOf(1f) }
    var pinchPanX by remember { mutableFloatStateOf(0f) }
    var pinchPanY by remember { mutableFloatStateOf(0f) }
    val sleepAtEndState = rememberUpdatedState(sleepAtEpisodeEnd)
    var equalizer by remember { mutableStateOf<android.media.audiofx.Equalizer?>(null) }
    var scrubbing by remember { mutableStateOf(false) }
    var scrubValue by remember { mutableFloatStateOf(0f) }
    var bufferedMs by remember { mutableLongStateOf(0L) }
    var playbackEnded by remember { mutableStateOf(false) }
    // Aspect-ratio toast (tap cycles Fit/Fill/Zoom, no list).
    var aspectToast by remember {
        mutableStateOf<Pair<String, String>?>(null)
    }
    // v1.2.63 batch state
    val playerScope = rememberCoroutineScope()
    val delayPrefs = remember {
        context.getSharedPreferences("player_sync", android.content.Context.MODE_PRIVATE)
    }
    val delayKey = "audio_delay_" + request.type + "_" +
        request.itemId.ifBlank { request.title }
    var audioDelayMs by remember(request.url) {
        mutableLongStateOf(delayPrefs.getLong(delayKey, 0L))
    }
    // Synchronous per-title delay write: host-scoped processor/
    // holder must hold THIS title's values before any effect
    // prepares/flushes the reused player.
    audioDelayProcessor.delayMs = audioDelayMs
    subtitleDelayHolder.delayMs = subtitleDelayMs
    var showAudioDelayDialog by remember { mutableStateOf(false) }
    var subtitleSizeSp by remember {
        mutableIntStateOf(
            if (session.subtitleSizeSp > 0) session.subtitleSizeSp
            else settings.subtitleSizeSp
        )
    }
    // Subtitle look, editable in-player with a live preview
    // (v1.2.156). Local state drives the overlay + embedded
    // CaptionStyle instantly; every change persists to settings
    // (per-viewer) so Settings and the next title match.
    var subtitleColorName by remember {
        mutableStateOf(settings.subtitleColor)
    }
    var subtitleBackgroundOn by remember {
        mutableStateOf(settings.subtitleBackground)
    }
    var subtitleBoldOn by remember {
        mutableStateOf(settings.subtitleBold)
    }
    var subtitleOutlineOn by remember {
        mutableStateOf(settings.subtitleOutline)
    }
    fun persistSubtitleStyle() {
        onPersistSubtitleStyle(
            subtitleSizeSp, subtitleColorName, subtitleBackgroundOn,
            subtitleBoldOn, subtitleOutlineOn,
        )
    }
    var showSubtitleSearch by remember { mutableStateOf(false) }
    var subtitleLanguage by remember {
        mutableStateOf(
            session.subtitleLanguage.ifBlank {
                settings.preferredSubtitleLanguage.ifBlank { "ar" }
            }
        )
    }
    var subtitleResults by remember {
        mutableStateOf<List<SubtitleSearch.Result>>(emptyList())
    }
    var subtitleStatus by remember { mutableStateOf("") }
    var subtitleBusy by remember { mutableStateOf(false) }
    var showWatchTogether by remember {
        mutableStateOf(request.openWatchTogether)
    }
    // Auto-recovery (Batch A): URL actually playing. A live
    // channel that only works in the other format starts in the
    // remembered format for THIS channel (per-channel memory),
    // instead of failing on the global setting every time.
    val formatPrefs = remember {
        context.getSharedPreferences(
            "player_format", android.content.Context.MODE_PRIVATE,
        )
    }
    val channelFormatKey = remember(request.url, request.itemId) {
        if (request.type == ContentType.LIVE && !request.isCatchup) {
            PlaybackRecovery.channelKey(request.url, request.itemId)
        } else {
            ""
        }
    }
    var activePlaybackUrl by remember(request.url) {
        val remembered = PlaybackRecovery.rememberedFormat(
            formatPrefs.getString("channel_formats", "").orEmpty(),
            channelFormatKey,
        )
        mutableStateOf(
            if (remembered != null) {
                PlaybackRecovery.withLiveFormat(request.url, remembered)
            } else {
                request.url
            }
        )
    }
    // Bounded recovery incident state; resets after 30s of
    // stable playing or on manual Retry. Never loops forever.
    var recoveryAttempt by remember(request.url) { mutableIntStateOf(0) }
    var hasPlayedThisTitle by remember(request.url) { mutableStateOf(false) }
    // Local playback deliberately stopped for a download /
    // external-player handoff (max-1 connection). Play resumes.
    var localStoppedForHandoff by remember(request.url) {
        mutableStateOf(false)
    }
    var handoffResumeMs by remember(request.url) { mutableLongStateOf(0L) }
    // Stats v2 counters (only written while stats/info visible).
    var droppedFramesTotal by remember(request.url) { mutableIntStateOf(0) }
    var bandwidthKbps by remember(request.url) { mutableIntStateOf(0) }
    // Applied external/online subtitle, kept across recovery
    // reloads and player rebuilds (audio/subtitle delay).
    var appliedSubtitleUri by remember(request.url) { mutableStateOf("") }
    var appliedSubtitleMime by remember(request.url) { mutableStateOf("") }
    var appliedSubtitleLanguage by remember(request.url) {
        mutableStateOf("")
    }
    // What the selector shows for the applied external subtitle.
    // Searched/local subtitles are overlay cues, not ExoPlayer
    // tracks, so without this row the chosen subtitle vanished
    // from the selector the moment it was picked (v1.2.156).
    var appliedSubtitleLabel by remember(request.url) {
        mutableStateOf("")
    }
    var appliedSubtitleSource by remember(request.url) {
        mutableStateOf("")
    }
    var subtitleAutoAttempted by remember(request.url) {
        mutableStateOf(false)
    }
    // Searched/local subtitles render as an overlay from
    // parsed cues — applying one never reloads the media
    // item, never discards the buffer and never opens a
    // second max-1 connection (the old reload + immediate
    // seek-back + user forward-seek sequence stalled).
    var externalCues by remember(request.url) {
        mutableStateOf<List<ExternalSubtitles.Cue>>(emptyList())
    }
    var externalCueText by remember(request.url) {
        mutableStateOf("")
    }
    // Retained-but-inactive external subtitle: switching to Off or
    // an embedded track keeps the downloaded subtitle in the
    // selector (unselected); tapping it reactivates instantly
    // from retained cues — no re-download, no stream reload.
    var externalActive by remember(request.url) {
        mutableStateOf(false)
    }
    // Seek generation: every user seek/load restarts the
    // stall watchdog, so time spent buffering BEFORE the
    // seek can never declare the post-seek load stalled.
    var seekGeneration by remember(request.url) {
        mutableIntStateOf(0)
    }
    // Coalesced relative seeks: rapid +10s taps accumulate
    // into ONE seek instead of one range request per tap.
    var pendingSeekTargetMs by remember(request.url) {
        mutableLongStateOf(-1L)
    }
    var pendingSeekJob by remember(request.url) {
        mutableStateOf<Job?>(null)
    }
    // True while this title is playing on the TV: Continue
    // Watching must persist the CAST position, never the paused
    // phone player's stale spot.
    var castActive by remember(request.url) { mutableStateOf(false) }
    // Cast generation gate (structural phase): identity this
    // screen would claim, the token it currently owns (if
    // any), and mismatch flags when a DIFFERENT title's cast
    // was adopted for transport/stop only — its progress must
    // never persist into this title, and local autoplay is
    // blocked while it owns the single connection.
    val castIdentity = remember(request.url, request.title) {
        listOf(
            request.type.name,
            request.seriesId.ifBlank { request.itemId },
            request.episodeIndex.toString(),
            request.title,
        ).joinToString("|")
    }
    var castToken by remember(request.url) {
        mutableStateOf<CastGate.Token?>(null)
    }
    var castTitleMismatch by remember(request.url) {
        mutableStateOf(false)
    }
    var dlnaTitleMismatch by remember(request.url) {
        mutableStateOf(false)
    }
    var showCastDialog by remember { mutableStateOf(false) }
    var castStatus by remember { mutableStateOf("") }
    var castVolume by remember { mutableFloatStateOf(0.5f) }
    var castPlaying by remember { mutableStateOf(true) }
    var dlnaDevices by remember { mutableStateOf<List<Dlna.Device>>(emptyList()) }
    var dlnaDevice by remember { mutableStateOf<Dlna.Device?>(null) }
    // Last polled TV position/duration while DLNA casting: the
    // local player is paused at the pre-cast spot, so Continue
    // Watching must persist the TV's progress (audit v1.2.83 —
    // the 5s ticker kept re-saving the paused local position and
    // no DLNA progress was ever recorded).
    var dlnaPositionMs by remember { mutableLongStateOf(0L) }
    var dlnaDurationMs by remember { mutableLongStateOf(0L) }
    // Play/pause intent of the outgoing player, for rebuilds.
    var lastPlayWhenReady by remember(request.url) {
        mutableStateOf<Boolean?>(null)
    }
    var dlnaStatus by remember { mutableStateOf("") }
    var dlnaDiagnostics by remember { mutableStateOf("") }
    var dlnaBusy by remember { mutableStateOf(false) }
    var dlnaVolume by remember { mutableFloatStateOf(30f) }
    var dlnaPlaying by remember { mutableStateOf(true) }
    var dlnaSeekBusy by remember { mutableStateOf(false) }
    var dlnaSeekTargetMs by remember { mutableLongStateOf(-1L) }
    var showDlnaDiagnostics by remember { mutableStateOf(false) }
    var lastSubtitleUrl by remember { mutableStateOf("") }
    var lastSubtitleLanguage by remember {
        mutableStateOf(session.subtitleLanguage)
    }
    var sessionTracksApplied by remember(request.url) { mutableStateOf(false) }
    var audioUnsupportedHintShown by remember(request.url) {
        mutableStateOf(false)
    }

    /** Claim the cast gate for this title; supersedes any
     *  previous cast (its async completions go stale). */
    fun claimCast(
        owner: CastOwnership.Owner,
        mismatch: Boolean = false,
    ): CastGate.Token {
        val token = CastGate.claim(owner, castIdentity)
        castToken = token
        castTitleMismatch = mismatch &&
            owner == CastOwnership.Owner.CHROMECAST
        dlnaTitleMismatch = mismatch &&
            owner == CastOwnership.Owner.DLNA
        return token
    }

    /** Adopt an already-live cast without superseding its
     *  generation when the gate already holds it. A different
     *  title keeps its original identity in the gate; this
     *  screen only gets transport/stop and mismatch guards. */
    fun adoptCast(
        owner: CastOwnership.Owner,
        mismatch: Boolean,
    ): CastGate.Token {
        val held = CastGate.currentToken()
        val token = if (held != null && held.owner == owner &&
            (mismatch || held.identity == castIdentity)
        ) {
            held
        } else {
            CastGate.claim(owner, castIdentity)
        }
        castToken = token
        castTitleMismatch = mismatch &&
            owner == CastOwnership.Owner.CHROMECAST
        dlnaTitleMismatch = mismatch &&
            owner == CastOwnership.Owner.DLNA
        return token
    }

    /** Mark an explicit episode/channel transition as cast-led
     *  so the next screen re-casts instead of autoplaying the
     *  phone beside the TV. Different-title casts are never
     *  silently switched: navigation stays blocked by the gate
     *  until that cast is stopped. */
    fun markPendingCastNav() {
        if (dlnaDevice != null && !dlnaTitleMismatch) {
            pendingDlnaEpisodeNav = true
        } else if (castActive && !castTitleMismatch) {
            pendingCastNextEpisode = true
        }
    }

    fun navEpisode(delta: Int) {
        markPendingCastNav()
        onEpisodeNav(delta)
    }

    fun navZap(delta: Int) {
        markPendingCastNav()
        onZap(delta)
    }

    fun navZapIndex(index: Int) {
        markPendingCastNav()
        onZapIndex(index)
    }

    /** Release only this screen's own generation. */
    fun releaseCast(token: CastGate.Token? = castToken) {
        if (CastGate.release(token) && castToken == token) {
            castToken = null
        }
    }

    fun castGateHeld(): Boolean =
        CastGate.currentToken()?.owner?.let {
            it != CastOwnership.Owner.PHONE
        } == true

    val wtSession by WatchTogetherSession.state.collectAsStateWithLifecycle()
    var epgPrograms by remember(request.itemId) {
        mutableStateOf<List<EpgProgram>>(emptyList())
    }
    // ---- Batch B: channel drawer + catch-up browser ----
    var showChannelDrawer by remember { mutableStateOf(false) }
    var catchupChannel by remember { mutableStateOf<StreamItem?>(null) }
    var catchupPrograms by remember {
        mutableStateOf<List<EpgProgram>?>(null)
    }
    // Current channel as a catalog item (drawer highlight,
    // Start Over / catch-up for the channel being watched).
    val currentLiveItem = remember(
        request.itemId, liveChannels, request.liveSiblings,
    ) {
        liveChannels.firstOrNull { it.id == request.itemId }
            ?: request.liveSiblings.firstOrNull {
                it.id == request.itemId
            }
    }
    LaunchedEffect(catchupChannel?.id) {
        val channel = catchupChannel ?: return@LaunchedEffect
        catchupPrograms = null
        catchupPrograms = runCatching {
            onFetchFullEpg(channel.id)
        }.getOrDefault(emptyList())
    }
    /**
     * Arabic SRT bytes for the DLNA sidecar (Batch B, opt-in).
     * Prefers the subtitle already applied on the phone; else
     * searches Arabic online subtitles for this title/episode.
     * Null = cast without captions (never blocks the cast).
     * Runs BEFORE the phone player stops: subtitle APIs are not
     * the stream connection, so max-1 is untouched.
     */
    suspend fun dlnaArabicSrtBytes(): ByteArray? {
        if (!settings.dlnaArabicSubtitles ||
            request.type == ContentType.LIVE
        ) {
            return null
        }
        // 1) Already-applied external subtitle (downloaded or
        // picked file), when it is Arabic.
        if (externalActive && appliedSubtitleUri.isNotBlank()) {
            val bytes = runCatching {
                context.contentResolver.openInputStream(
                    Uri.parse(appliedSubtitleUri)
                )?.use { it.readBytes() }
            }.getOrNull()
            if (bytes != null) {
                val format = when (appliedSubtitleMime) {
                    MimeTypes.TEXT_VTT -> "vtt"
                    MimeTypes.TEXT_SSA -> "ass"
                    else -> "srt"
                }
                val srt = SubtitleSearch.toSrt(
                    bytes, format, subtitleDelayMs,
                )
                if (srt.isNotBlank() && SubtitleSearch.isArabic(
                        appliedSubtitleLanguage, srt,
                    )
                ) {
                    return srt.toByteArray(Charsets.UTF_8)
                }
            }
        }
        // 2) Search Arabic subtitles for this title/episode.
        return runCatching {
            val episode = request.episodes
                .getOrNull(request.episodeIndex)
            val item = StreamItem(
                id = request.seriesId.ifBlank { request.itemId },
                name = request.seriesName.ifBlank {
                    request.title.substringBefore(" —")
                },
                icon = request.icon,
                type = request.type,
                releaseDate = request.seriesReleaseDate,
            )
            val imdbId = runCatching {
                ImdbRatings.ensureImdbId(item)
            }.getOrNull()
            val results = SubtitleSearch.search(
                title = item.name,
                language = "ar",
                imdbId = imdbId,
                season = episode?.season,
                episode = episode?.episodeNum,
            )
            val best = results.firstOrNull()
                ?: return@runCatching null
            val file = SubtitleSearch.download(
                best, context.cacheDir, 0L,
            ) ?: return@runCatching null
            val srt = SubtitleSearch.toSrt(
                file.readBytes(), best.format, subtitleDelayMs,
            )
            if (srt.isNotBlank() &&
                SubtitleSearch.isArabic(best.language, srt)
            ) {
                srt.toByteArray(Charsets.UTF_8)
            } else {
                null
            }
        }.getOrNull()
    }

    // Intro/credits timestamps for this episode (null = no data, no button).
    var skipSegments by remember(request.url) {
        mutableStateOf<EpisodeSegments?>(null)
    }

    LaunchedEffect(request.url) {
        // Per-title delay values into the host-scoped
        // processor/holder the reused player's renderers read.
        audioDelayProcessor.delayMs = audioDelayMs
        subtitleDelayHolder.delayMs = subtitleDelayMs
        if (pendingDlnaEpisodeNav) {
            // Series Next/Prev from the cast controls: re-cast
            // the new episode to the same TV at its resume spot;
            // phone stays stopped (single owner).
            pendingDlnaEpisodeNav = false
            val liveNow = request.type == ContentType.LIVE &&
                !request.isCatchup
            val device = DlnaRelay.castDevice
            if (device != null) {
                val token = claimCast(CastOwnership.Owner.DLNA)
                // Arabic sidecar first (not the stream
                // connection), then free max-1 for the TV.
                val srtBytes = dlnaArabicSrtBytes()
                if (!CastGate.isCurrent(token)) {
                    dlnaBusy = false
                    return@LaunchedEffect
                }
                player.pause()
                player.stop()
                val relay = DlnaRelay.start(
                    context = context,
                    upstreamUrl = activePlaybackUrl,
                    ext = request.ext,
                    userAgent = settings.effectiveUserAgent(),
                    headers = request.httpHeaders,
                    isLive = liveNow,
                )
                DlnaRelay.setSubtitle(srtBytes)
                DlnaRelay.attachCast(
                    device, request.title, durationMs,
                    ext = request.ext, posterUrl = request.icon,
                    isLive = liveNow,
                )
                DlnaRelay.progressSaver = { pos, dur ->
                    onSaveContinue(pos, dur)
                }
                DlnaCastService.start(
                    context, device.name, request.title,
                )
                dlnaBusy = true
                runCatching {
                    Dlna.playOn(
                        device = device,
                        url = activePlaybackUrl,
                        relayUrl = relay?.url.orEmpty(),
                        ext = request.ext,
                        title = request.title,
                        posterUrl = request.icon,
                        startMs = request.resumePositionMs,
                        isLive = liveNow,
                        durationMs = durationMs,
                        subtitleUrl = DlnaRelay.subtitleUrl(),
                    )
                }.onSuccess {
                    // Stale generation: a newer cast/phone
                    // claim owns playback; touch nothing.
                    if (!CastGate.isCurrent(token)) {
                        dlnaBusy = false
                        return@LaunchedEffect
                    }
                    DlnaRelay.markCastLive()
                    dlnaDevice = device
                    dlnaPlaying = true
                    dlnaPositionMs = request.resumePositionMs
                    DlnaRelay.lastPositionMs =
                        request.resumePositionMs
                    dlnaStatus = ""
                }.onFailure { error ->
                    if (!CastGate.isCurrent(token)) {
                        dlnaBusy = false
                        return@LaunchedEffect
                    }
                    releaseCast(token)
                    DlnaRelay.stop(preserveEnded = true)
                    DlnaCastService.stop(context)
                    dlnaStatus = error.message
                        ?: "TV rejected the episode"
                    player.prepare()
                    if (request.resumePositionMs > 0L) {
                        player.seekTo(request.resumePositionMs)
                    }
                    player.play()
                }
                dlnaBusy = false
            }
        }
        if (pendingCastNextEpisode) {
            pendingCastNextEpisode = false
            val session = CastSupport.currentSession(context)
            if (session != null) {
                // Claim before load and stop local immediately:
                // the old 800ms delay was a window where the load
                // effect could autoplay the phone beside the TV.
                val token = claimCast(
                    CastOwnership.Owner.CHROMECAST,
                )
                player.pause(); player.stop()
                CastSupport.load(
                    session = session,
                    url = activePlaybackUrl,
                    title = request.title,
                    posterUrl = request.icon,
                    ext = request.ext,
                    isLive = request.type == ContentType.LIVE &&
                        !request.isCatchup,
                    startMs = if (request.type ==
                        ContentType.LIVE && !request.isCatchup
                    ) 0L
                    else request.resumePositionMs,
                    subtitleUrl = lastSubtitleUrl,
                    subtitleLanguage = lastSubtitleLanguage,
                ) { ok, message ->
                    if (!CastGate.isCurrent(token)) {
                        return@load
                    }
                    castActive = ok
                    castStatus = message
                    if (!ok) {
                        releaseCast(token)
                        player.prepare()
                        if (!(request.type == ContentType.LIVE &&
                                !request.isCatchup) &&
                            request.resumePositionMs > 0L
                        ) {
                            player.seekTo(request.resumePositionMs)
                        }
                        player.play()
                    }
                }
            }
        }
    }
    val saveContinueState = rememberUpdatedState(onSaveContinue)
    // Last known position/duration from the 250ms ticker, so the
    // exit save never reads a released player (position 0) and
    // loses the resume spot (v1.2.40).
    val lastPositionState = rememberUpdatedState(positionMs)
    val lastDurationState = rememberUpdatedState(durationMs)
    val castActiveState = rememberUpdatedState(castActive)
    val dlnaActiveState = rememberUpdatedState(dlnaDevice != null)
    val dlnaPositionState = rememberUpdatedState(dlnaPositionMs)
    val dlnaDurationState = rememberUpdatedState(dlnaDurationMs)
    val castTokenState = rememberUpdatedState(castToken)
    val castMismatchState = rememberUpdatedState(castTitleMismatch)
    val dlnaMismatchState = rememberUpdatedState(dlnaTitleMismatch)
    val isLive = request.type == ContentType.LIVE && !request.isCatchup

    /**
     * One DLNA seek path for every control (cast sheet ±10s,
     * cast seeker, main player ±10s/seek bar/double-tap):
     * coalesces rapid taps to the latest target, moves the UI
     * optimistically, then Dlna.seekWithFallback tries SOAP
     * dialects and finally the relay clip restart. Before
     * v1.2.97 the main player controls seeked the stopped local
     * player and the cast ±10s never moved Samsung TVs.
     */
    fun requestDlnaSeek(rawTargetMs: Long) {
        val device = dlnaDevice ?: return
        val dur = dlnaDurationMs.coerceAtLeast(durationMs)
            .coerceAtLeast(DlnaRelay.lastDurationMs)
        var target = rawTargetMs.coerceAtLeast(0L)
        if (dur > 0L) {
            target = target.coerceAtMost((dur - 2_000L).coerceAtLeast(0L))
        }
        dlnaSeekTargetMs = target
        DlnaRelay.noteSeekActivity()
        dlnaPositionMs = target
        positionMs = target
        if (dlnaSeekBusy) return
        dlnaSeekBusy = true
        playerScope.launch {
            try {
                while (dlnaSeekTargetMs >= 0L) {
                    val t = dlnaSeekTargetMs
                    dlnaSeekTargetMs = -1L
                    val d = dlnaDurationMs.coerceAtLeast(durationMs)
                        .coerceAtLeast(DlnaRelay.lastDurationMs)
                    dlnaStatus = ""
                    Dlna.seekWithFallback(
                        device, t, d, request.ext, request.title,
                        request.icon,
                        fromMs = DlnaRelay.lastPositionMs,
                    )
                    runCatching { Dlna.effectivePositionInfo(device) }
                        .onSuccess { (pos, du) ->
                            if (pos > 0L) {
                                dlnaPositionMs = pos
                                positionMs = pos
                                DlnaRelay.lastPositionMs = pos
                            }
                            if (du > 0L) {
                                dlnaDurationMs = du
                                durationMs = du
                                DlnaRelay.lastDurationMs = du
                            }
                        }
                    if (!isLive && t > 0L &&
                        !dlnaMismatchState.value
                    ) {
                        saveContinueState.value(t, d)
                    }
                }
            } catch (e: Exception) {
                dlnaStatus = e.message
                    ?: "The TV couldn't seek this title"
                dlnaSeekTargetMs = -1L
            } finally {
                dlnaSeekBusy = false
                dlnaDiagnostics = DlnaRelay.diagnostics()
            }
        }
    }

    fun requestDlnaSeekBy(deltaMs: Long) {
        val base = if (dlnaPositionMs > 0L) dlnaPositionMs
        else DlnaRelay.lastPositionMs
        requestDlnaSeek(base + deltaMs)
    }

    fun toggleDlnaPlayPause() {
        val device = dlnaDevice ?: return
        val wasPlaying = dlnaPlaying
        dlnaPlaying = !wasPlaying
        playerScope.launch {
            runCatching {
                if (wasPlaying) Dlna.pause(device)
                else Dlna.resume(device)
            }.onFailure {
                dlnaPlaying = wasPlaying
                dlnaStatus = "TV didn't respond — try again"
            }
        }
    }


    /**
     * Chromecast transport (structural phase): main-player
     * controls route to the cast owner. Before this, center
     * play/±10s/seek-bar/double-tap seeked the stopped local
     * player while Chromecast kept playing — only the cast
     * sheet controlled the TV.
     */
    fun requestCastSeek(targetMs: Long) {
        val session = CastSupport.currentSession(context) ?: return
        val target = targetMs.coerceAtLeast(0L)
        CastSupport.seek(session, target)
        positionMs = target
    }

    fun requestCastSeekBy(deltaMs: Long) {
        val session = CastSupport.currentSession(context) ?: return
        val base = CastSupport.positionMs(session)
            .takeIf { it > 0L } ?: positionMs
        requestCastSeek(base + deltaMs)
    }

    fun toggleCastPlayPause() {
        val session = CastSupport.currentSession(context) ?: return
        castPlaying = !castPlaying
        if (castPlaying) CastSupport.play(session)
        else CastSupport.pause(session)
    }

    /**
     * One phone seek, watchdog-aware. Seeking inside the
     * already-buffered range is instant and needs no network;
     * seeking outside it restarts the stall clock so the new
     * load gets its own full patience.
     */
    fun phoneSeekTo(
        targetMs: Long,
        exact: Boolean = false,
        exactToleranceMs: Long = 750L,
    ) {
        val target = targetMs.coerceAtLeast(0L)
        pendingSeekJob?.cancel()
        pendingSeekJob = null
        pendingSeekTargetMs = -1L
        seekGeneration += 1
        if (!isLive) {
            // Distance-aware sync tolerance (seconds or
            // minutes): exact inside the buffer, nearby
            // keyframe outside it instead of exact-frame
            // hunting over a fresh range request.
            val current = runCatching { player.currentPosition }
                .getOrDefault(positionMs)
            val buffered = runCatching { player.bufferedPosition }
                .getOrDefault(0L)
            val backBufferMs = PlaybackTuning
                .forProfile(settings.bufferProfile).backBufferMs
            val inBuffer = target in
                (current - backBufferMs)..buffered
            val tolerance = if (exact) {
                PlaybackRecovery.preciseSeekToleranceMs(
                    exactToleranceMs, inBuffer,
                )
            } else
                PlaybackRecovery.seekToleranceMs(
                    kotlin.math.abs(target - current), inBuffer,
                )
            runCatching {
                player.setSeekParameters(
                    if (tolerance == 0L) {
                        SeekParameters.EXACT
                    } else {
                        SeekParameters(
                            tolerance * 1_000L,
                            tolerance * 1_000L,
                        )
                    }
                )
            }
        }
        player.seekTo(target)
        positionMs = target
    }

    /**
     * Exact seek for resume / recovery / Watch Together /
     * Skip Intro, where landing up to 2s off would break the
     * promise. Transport seeks keep the sync tolerance.
     */
    fun exactPhoneSeekTo(
        targetMs: Long,
        toleranceMs: Long = 750L,
    ) {
        // Precise-but-fast: exact in-buffer, 750ms keyframe
        // window outside it. WT/Skip Intro pass 0 = exact.
        phoneSeekTo(
            targetMs, exact = true,
            exactToleranceMs = toleranceMs,
        )
    }

    /** Route a relative seek to whoever owns playback. */
    fun transportSeekBy(deltaMs: Long) {
        if (castGateHeld() && dlnaDevice == null && !castActive) {
            gestureHint = "Sending to TV…"
            return
        }
        when (CastOwnership.owner(dlnaDevice != null, castActive)) {
            CastOwnership.Owner.DLNA -> requestDlnaSeekBy(deltaMs)
            CastOwnership.Owner.CHROMECAST ->
                requestCastSeekBy(deltaMs)
            CastOwnership.Owner.PHONE -> {
                // Coalesce rapid taps: accumulate onto the
                // pending target and issue ONE seek after a
                // short quiet window. One range request per
                // tap on a max-1 account is how seeks stalled.
                // A target already inside the buffer seeks
                // immediately (no network involved).
                val base = if (pendingSeekTargetMs >= 0L) {
                    pendingSeekTargetMs
                } else {
                    maxOf(player.currentPosition, positionMs)
                }
                val target = (base + deltaMs).coerceAtLeast(0L)
                positionMs = target
                val buffered = runCatching {
                    player.bufferedPosition
                }.getOrDefault(0L)
                val backBufferMs = PlaybackTuning
                    .forProfile(settings.bufferProfile).backBufferMs
                val currentPos = runCatching {
                    player.currentPosition
                }.getOrDefault(positionMs)
                if (target in (currentPos - backBufferMs)..buffered) {
                    phoneSeekTo(target)
                } else {
                    pendingSeekTargetMs = target
                    pendingSeekJob?.cancel()
                    pendingSeekJob = playerScope.launch {
                        delay(120L)
                        if (pendingSeekTargetMs == target) {
                            phoneSeekTo(target)
                        }
                    }
                }
            }
        }
    }

    /** Route an absolute seek to whoever owns playback. */
    fun transportSeekTo(targetMs: Long) {
        if (castGateHeld() && dlnaDevice == null && !castActive) {
            gestureHint = "Sending to TV…"
            return
        }
        when (CastOwnership.owner(dlnaDevice != null, castActive)) {
            CastOwnership.Owner.DLNA -> requestDlnaSeek(targetMs)
            CastOwnership.Owner.CHROMECAST ->
                requestCastSeek(targetMs)
            CastOwnership.Owner.PHONE -> phoneSeekTo(targetMs)
        }
        positionMs = targetMs.coerceAtLeast(0L)
    }

    // ---- Batch A: auto-recovery / handoff / subtitle helpers ----
    // All side effects live here; the decisions are pure and
    // unit-tested in PlaybackRecovery. Nothing here runs while
    // playback is working — recovery starts only on a stall
    // (watchdog below) or a player error.

    fun mediaItemFor(url: String): MediaItem {
        // Path-suffix only (query/fragment ignored) + real
        // Matroska/WebM/MP4 types: no wrong-source detour from
        // a ".ts" substring in a query, no extractor sniff wait
        // for the common Xtream containers.
        val mime = PlaybackTuning.mimeTypeFor(url)
        return MediaItem.Builder()
            .setUri(url)
            .apply { if (mime != null) setMimeType(mime) }
            .apply {
                if (PlaybackRecovery.shouldApplyLiveLatency(
                        isLive, mime,
                    )
                ) {
                    val latency = PlaybackRecovery.liveLatency(
                        settings.bufferProfile.name
                    )
                    setLiveConfiguration(
                        MediaItem.LiveConfiguration.Builder()
                            .setTargetOffsetMs(latency.targetOffsetMs)
                            .setMinOffsetMs(latency.minOffsetMs)
                            .setMaxOffsetMs(latency.maxOffsetMs)
                            .build()
                    )
                }
            }
            .apply {
                if (settings.backgroundAudio) {
                    // Notification / lock-screen / Bluetooth
                    // metadata (Batch B, opt-in only).
                    val episode = request.episodes
                        .getOrNull(request.episodeIndex)
                    val subtitle = when {
                        request.catchupProgramTitle.isNotBlank() ->
                            request.catchupProgramTitle
                        episode != null ->
                            "S${episode.season} E${episode.episodeNum}" +
                                if (episode.title.isNotBlank()) {
                                    " • ${episode.title}"
                                } else {
                                    ""
                                }
                        else -> ""
                    }
                    setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(request.title)
                            .setArtist(subtitle.ifBlank { "Streamora" })
                            .apply {
                                if (request.icon.startsWith("http")) {
                                    setArtworkUri(Uri.parse(request.icon))
                                }
                            }
                            .build()
                    )
                }
            }
            // No external SubtitleConfiguration: searched/local
            // subtitles render from parsed cues as an overlay,
            // so recovery/rebuild reloads never re-attach (and
            // never duplicate) them, and applying one never
            // reloads this item at all.
            .build()
    }

    /** Load [url] at [resumeMs] (live rejoins the live edge). */
    fun loadPlaybackUrl(url: String, resumeMs: Long, hint: String? = null) {
        if (castGateHeld()) {
            gestureHint = "Casting owns playback — stop it first"
            return
        }
        activePlaybackUrl = url
        seekGeneration += 1
        localStoppedForHandoff = false
        errorText = null
        isBuffering = true
        if (hint != null) gestureHint = hint
        player.setMediaItem(mediaItemFor(url))
        player.prepare()
        if (!isLive && resumeMs > 0L) exactPhoneSeekTo(resumeMs)
        player.playWhenReady = true
    }

    fun recoveryResumeMs(): Long =
        runCatching { player.currentPosition }.getOrDefault(0L)
            .coerceAtLeast(0L)
            .takeIf { it > 0L } ?: request.resumePositionMs

    /**
     * One bounded recovery step. Returns false when the bounded
     * steps are exhausted (caller shows the real error) or when
     * recovery must not run (casting owns playback, local
     * handoff stop, user paused).
     */
    fun attemptRecovery(reason: String): Boolean {
        if (dlnaDevice != null || castActive || castGateHeld() ||
            localStoppedForHandoff || !player.playWhenReady
        ) {
            // Casting owns playback, a handoff stopped local, or
            // the user paused: never auto-recover over them.
            return false
        }
        val canFlip = isLive &&
            PlaybackRecovery.flipLiveFormat(activePlaybackUrl) != null
        val backupTarget = PlaybackRecovery.backupTarget(
            activePlaybackUrl, request.url, request.fallbackUrl,
        )
        val action = PlaybackRecovery.nextAction(
            recoveryAttempt, canFlip, backupTarget != null,
        )
        if (action == PlaybackRecovery.Action.GIVE_UP) return false
        val attemptIndex = recoveryAttempt
        val maxAttempts = PlaybackRecovery.maxAttempts(
            canFlip, backupTarget != null,
        )
        recoveryAttempt += 1
        val targetUrl = when (action) {
            PlaybackRecovery.Action.FLIP_FORMAT ->
                PlaybackRecovery.flipLiveFormat(activePlaybackUrl)
                    ?: activePlaybackUrl
            PlaybackRecovery.Action.TRY_BACKUP ->
                backupTarget ?: activePlaybackUrl
            else -> activePlaybackUrl
        }
        val formatName = PlaybackRecovery.liveFormatOf(targetUrl)
            ?.name ?: ""
        val hint = when (action) {
            PlaybackRecovery.Action.RETRY_SAME ->
                if (reason == "stall") {
                    "Connection stalled — retrying " +
                        "(${attemptIndex + 1}/$maxAttempts)…"
                } else {
                    "Stream failed — retrying " +
                        "(${attemptIndex + 1}/$maxAttempts)…"
                }
            PlaybackRecovery.Action.FLIP_FORMAT ->
                "Trying $formatName format for this channel…"
            PlaybackRecovery.Action.TRY_BACKUP ->
                "Trying backup server…"
            PlaybackRecovery.Action.GIVE_UP -> ""
        }
        val resumeMs = recoveryResumeMs()
        errorText = null
        isBuffering = true
        gestureHint = hint
        // Stop the dying loader NOW, before the backoff: the
        // wait only frees the max-1 slot if the old connection
        // is actually closed during it. The old code waited
        // with the stalled connection still open, then opened
        // the retry against it.
        pendingSeekJob?.cancel()
        pendingSeekJob = null
        pendingSeekTargetMs = -1L
        runCatching { player.stop() }
        playerScope.launch {
            delay(PlaybackRecovery.backoffMs(attemptIndex))
            // User may have paused, handed off, or started
            // casting during the backoff — never fight them.
            if (localStoppedForHandoff || dlnaDevice != null ||
                castActive || castGateHeld() ||
                !player.playWhenReady
            ) {
                return@launch
            }
            loadPlaybackUrl(targetUrl, resumeMs)
        }
        return true
    }

    /**
     * Max-1 hazard guard for Download / External player: stop
     * local playback first so the other consumer gets the single
     * connection. Returns false when casting owns playback
     * (blocked with an explanation instead of killing the cast).
     */
    fun stopLocalForHandoff(what: String): Boolean {
        when (
            PlaybackRecovery.handoffDecision(
                activePlaybackUrl,
                castOwnsPlayback = dlnaDevice != null || castActive,
            )
        ) {
            PlaybackRecovery.Handoff.BLOCK_CASTING -> {
                gestureHint = "Stop casting first — your account " +
                    "allows one connection, and the TV is using it"
                return false
            }
            PlaybackRecovery.Handoff.PROCEED -> return true
            PlaybackRecovery.Handoff.STOP_LOCAL_FIRST -> Unit
        }
        handoffResumeMs = recoveryResumeMs()
        if (!isLive && handoffResumeMs > 0L) {
            saveContinueState.value(handoffResumeMs, durationMs)
        }
        player.pause()
        player.stop()
        localStoppedForHandoff = true
        isBuffering = false
        isPlaying = false
        gestureHint = "Playback stopped so $what can use your " +
            "single connection — press Play to resume here"
        return true
    }

    /**
     * Apply an online subtitle result WITHOUT touching the
     * stream: download, parse cues, render as an overlay.
     * The old path replaced the media item, discarded the
     * buffer, reopened the max-1 connection and seeked back;
     * forwarding a few seconds during that reload stalled
     * playback dead. Subtitle delay shifts cue lookup live.
     */
    suspend fun applyOnlineSubtitle(
        result: SubtitleSearch.Result,
    ): Boolean {
        val file = runCatching {
            SubtitleSearch.download(result, context.cacheDir, 0L)
        }.getOrNull() ?: return false
        val cues = runCatching {
            kotlinx.coroutines.withContext(
                kotlinx.coroutines.Dispatchers.IO,
            ) {
                ExternalSubtitles.parse(
                    file.readBytes(), result.format,
                )
            }
        }.getOrDefault(emptyList())
        if (cues.isEmpty()) return false
        appliedSubtitleUri = Uri.fromFile(file).toString()
        appliedSubtitleMime = when (result.format) {
            "vtt" -> MimeTypes.TEXT_VTT
            "ass", "ssa" -> MimeTypes.TEXT_SSA
            else -> MimeTypes.APPLICATION_SUBRIP
        }
        appliedSubtitleLanguage = result.language
        appliedSubtitleLabel = result.label
        appliedSubtitleSource = "Online subtitle"
        externalCues = cues
        externalCueText = ""
        externalActive = true
        // Embedded text off so two subtitle lines never stack.
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        lastSubtitleUrl = result.downloadUrl
        lastSubtitleLanguage = result.language
        saveSession {
            it.copy(
                subtitleLanguage = result.language,
                subtitlesOff = false,
                autoApplySubtitles = true,
            )
        }
        return true
    }

    /** Subtitle delay change from any sheet; rebuilds only at zero. */
    fun setSubtitleDelay(newMs: Long) {
        val clamped = PlaybackRecovery.clampSubtitleDelay(newMs)
        subtitleDelayMs = clamped
        subtitleDelayHolder.delayMs = clamped
        saveSession { it.copy(subtitleDelayMs = clamped) }
        // Overlay cues shift by lookup, so external subtitles
        // never need the delay renderer (or its player
        // rebuild/reload) at all.
        val needsRenderer = clamped != 0L &&
            !(externalActive && externalCues.isNotEmpty())
        if (needsRenderer != useSubtitleDelayRenderer) {
            // Crossing zero (or re-enabling after an error
            // fallback) rebuilds the player at this position,
            // with the applied subtitle kept via mediaItemFor.
            rebuildResumeMs = runCatching { player.currentPosition }
                .getOrDefault(0L).coerceAtLeast(0L)
            useSubtitleDelayRenderer = needsRenderer
        }
    }

    // Re-entering while a cast may still be live on the TV:
    // VERIFY before adopting. Same title adopts transport and
    // phone stays stopped. A different title also adopts only
    // transport/stop, blocks local autoplay (max-1), and its
    // progress never persists into this title. Terminal/stale
    // casts release their generation and phone resumes at its
    // own exact spot.
    LaunchedEffect(Unit) {
        val held = CastGate.currentToken()
        val device = DlnaRelay.castDevice
        val dlnaLive = device != null &&
            DlnaRelay.castState != DlnaRelay.CastState.IDLE &&
            DlnaRelay.castState != DlnaRelay.CastState.STOPPING
        val castSession = CastSupport.currentSession(context)
        val castMediaTitle = castSession?.let {
            CastSupport.mediaTitle(it)
        }.orEmpty()

        // Stale gate cleanup: cast ended/disconnected while no
        // player screen was composed. Release only that exact
        // generation, then start this title if load was blocked.
        if (held != null && !pendingDlnaEpisodeNav &&
            !pendingCastNextEpisode &&
            ((held.owner == CastOwnership.Owner.DLNA && !dlnaLive) ||
                (held.owner == CastOwnership.Owner.CHROMECAST &&
                    castMediaTitle.isBlank()))
        ) {
            if (CastGate.release(held)) {
                player.prepare()
                if (!isLive && request.resumePositionMs > 0L) {
                    player.seekTo(request.resumePositionMs)
                }
                player.play()
            }
            return@LaunchedEffect
        }

        if (dlnaLive && device != null && dlnaDevice == null) {
            val mismatch = DlnaRelay.castTitle != request.title
            val starting = DlnaRelay.castState ==
                DlnaRelay.CastState.STARTING &&
                System.currentTimeMillis() -
                DlnaRelay.castStartedAtMs < 20_000L
            val transport = if (starting) {
                null
            } else {
                runCatching { Dlna.transportState(device) }
                    .getOrNull()
            }
            // A newer claim during verification owns playback.
            val heldNow = CastGate.currentToken()
            if (heldNow != null && held != null &&
                heldNow != held
            ) {
                return@LaunchedEffect
            }
            if (transport != null &&
                DlnaRelay.isTerminalTransport(transport)
            ) {
                val castPos = DlnaRelay.lastPositionMs
                    .takeIf { it > 0L } ?: request.resumePositionMs
                val castDur = DlnaRelay.lastDurationMs
                val token = adoptCast(
                    CastOwnership.Owner.DLNA, mismatch,
                )
                if (!CastGate.isCurrent(token)) {
                    return@LaunchedEffect
                }
                releaseCast(token)
                DlnaRelay.stop(preserveEnded = true)
                DlnaCastService.stop(context)
                if (!mismatch && !isLive && castPos > 0L) {
                    saveContinueState.value(castPos, castDur)
                }
                val ownPos = if (mismatch) {
                    request.resumePositionMs
                } else {
                    castPos
                }
                player.prepare()
                if (!isLive && ownPos > 0L) exactPhoneSeekTo(ownPos)
                player.play()
                dlnaStatus = "Casting ended — back on your phone"
            } else {
                if (transport != null) DlnaRelay.markCastLive()
                adoptCast(CastOwnership.Owner.DLNA, mismatch)
                player.pause()
                player.stop()
                dlnaDevice = device
                dlnaPlaying = transport != "PAUSED_PLAYBACK"
                dlnaPositionMs = DlnaRelay.lastPositionMs
                dlnaDurationMs = DlnaRelay.lastDurationMs
                if (!mismatch && dlnaPositionMs > 0L) {
                    positionMs = dlnaPositionMs
                }
                if (!mismatch) {
                    DlnaRelay.progressSaver = { pos, dur ->
                        saveContinueState.value(pos, dur)
                    }
                }
                if (mismatch) {
                    dlnaStatus =
                        "Another title is casting — stop it to " +
                            "play this one"
                    gestureHint = dlnaStatus
                }
            }
            return@LaunchedEffect
        }

        if (castSession != null && castMediaTitle.isNotBlank() &&
            !castActive
        ) {
            val mismatch = castMediaTitle != request.title
            adoptCast(CastOwnership.Owner.CHROMECAST, mismatch)
            player.pause()
            player.stop()
            castActive = true
            castPlaying = CastSupport.isPlaying(castSession)
            if (!mismatch) {
                val pos = CastSupport.positionMs(castSession)
                val dur = CastSupport.durationMs(castSession)
                if (pos > 0L) positionMs = pos
                if (dur > 0L) durationMs = dur
            }
            if (mismatch) {
                castStatus =
                    "Another title is casting — stop it to " +
                        "play this one"
                gestureHint = castStatus
            }
        }
    }

    /**
     * Progress to persist right now. While casting, the TV's
     * position wins — the paused phone player still sits at the
     * pre-cast spot and saving it would overwrite cast progress.
     */
    fun currentPersistProgress(): Pair<Long, Long> {
        val localPos = runCatching { player.currentPosition }
            .getOrDefault(0L)
        val localDur = runCatching { player.duration }.getOrDefault(0L)
        if (dlnaMismatchState.value || castMismatchState.value) {
            // Other title's cast progress must never overwrite
            // this title's resume spot.
            return request.resumePositionMs to
                lastDurationState.value
        }
        if (dlnaActiveState.value && dlnaPositionState.value > 0L) {
            return dlnaPositionState.value to
                dlnaDurationState.value.coerceAtLeast(lastDurationState.value)
        }
        if (!castActiveState.value) {
            return localPos.coerceAtLeast(lastPositionState.value) to
                localDur.coerceAtLeast(lastDurationState.value)
        }
        val session = CastSupport.currentSession(context)
        val castPos = session?.let { CastSupport.positionMs(it) } ?: 0L
        val castDur = session?.let { CastSupport.durationMs(it) } ?: 0L
        return CastSupport.persistPositionMs(
            castActive = true,
            localPositionMs = lastPositionState.value,
            castPositionMs = castPos,
        ) to CastSupport.persistDurationMs(
            castActive = true,
            localDurationMs = lastDurationState.value,
            castDurationMs = castDur,
        )
    }

    // Save resume position while the player is still alive, then leave.
    val exitPlayer: () -> Unit = {
        pendingCastNextEpisode = false
        pendingDlnaEpisodeNav = false
        val (pos, dur) = currentPersistProgress()
        saveContinueState.value(pos, dur)
        onBack()
    }

    // Locked: consume Back (stay locked) instead of letting
    // Android finish the activity. Drawer/catch-up close first.
    BackHandler {
        when {
            locked -> Unit
            catchupChannel != null -> catchupChannel = null
            showChannelDrawer -> showChannelDrawer = false
            else -> exitPlayer()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            // A live/starting cast is owned by DlnaCastService
            // (foreground service) so minimizing/leaving keeps
            // the TV playing; only tear the relay down when no
            // cast owns playback. Checking dlnaDevice alone
            // killed a cast whose adoption was still verifying.
            val castOwns = CastGate.currentToken()?.owner ==
                CastOwnership.Owner.DLNA ||
                (DlnaRelay.castDevice != null &&
                    (DlnaRelay.castState ==
                        DlnaRelay.CastState.LIVE ||
                        DlnaRelay.castState ==
                        DlnaRelay.CastState.STARTING))
            if (!dlnaActiveState.value && !castOwns) {
                DlnaRelay.stop()
                DlnaCastService.stop(context)
            }
        }
    }
    DisposableEffect(player) {
        // Hosted: the host owns release (zap/episode dispose is
        // a transition, not an exit; config rebuilds release
        // inside obtain). Self-owned: release as before.
        onDispose { if (playerHost == null) player.release() }
    }
    DisposableEffect(Unit) {
        val window = activity?.window
        val originalBrightness = window?.attributes?.screenBrightness ?: -1f
        onDispose {
            window?.let {
                val attrs = it.attributes
                attrs.screenBrightness = originalBrightness
                it.attributes = attrs
            }
        }
    }

    DisposableEffect(player, request.url) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                PlayerHolder.isPlaying = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                isBuffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_ENDED &&
                    PlaybackRecovery.endedDecision(
                        isLive = request.type == ContentType.LIVE,
                        isCatchup = request.isCatchup,
                        positionMs = runCatching {
                            player.currentPosition
                        }.getOrDefault(0L),
                        durationMs = runCatching {
                            player.duration
                        }.getOrDefault(0L),
                    ) == PlaybackRecovery.EndedDecision.RECOVER &&
                    attemptRecovery("ended")
                ) {
                    // Live EOF / truncated VOD: recover, never
                    // auto-next as if the title finished.
                    isBuffering = true
                    return
                }
                if (state == Player.STATE_ENDED) {
                    playbackEnded = true
                    isPlaying = false
                    PlayerHolder.isPlaying = false
                } else if (state == Player.STATE_READY) {
                    playbackEnded = false
                }
                if (state == Player.STATE_ENDED &&
                    MediumLater.sleepAtEndApplies(
                        sleepAtEndState.value,
                        request.episodeIndex in
                            0 until request.episodes.lastIndex,
                        request.type == ContentType.LIVE &&
                            !request.isCatchup,
                    )
                ) {
                    // Sleep at end of episode: pause here, never
                    // auto-advance into the next episode.
                    autoNextCountdown = -1
                    gestureHint = "Sleep timer: episode finished"
                    showControls = true
                } else if (state == Player.STATE_ENDED && settings.autoNextEpisode &&
                    request.episodes.isNotEmpty() &&
                    request.episodeIndex in 0 until request.episodes.lastIndex
                ) {
                    autoNextCountdown = 5
                }
                if (state == Player.STATE_READY) {
                    durationMs = player.duration.coerceAtLeast(0)
                    hasPlayedThisTitle = true
                    // Per-channel format memory (Batch A): this
                    // format just proved it works for this
                    // channel. Remember only deviations from the
                    // global setting, so changing the global
                    // setting later is still respected.
                    if (channelFormatKey.isNotBlank()) {
                        val playingFormat =
                            PlaybackRecovery.liveFormatOf(activePlaybackUrl)
                        if (playingFormat != null) {
                            val raw = formatPrefs
                                .getString("channel_formats", "").orEmpty()
                            val updated =
                                PlaybackRecovery.updateFormatMemory(
                                    raw, channelFormatKey,
                                    if (playingFormat ==
                                        settings.streamFormat
                                    ) {
                                        null
                                    } else {
                                        playingFormat
                                    },
                                )
                            if (updated != raw) {
                                formatPrefs.edit()
                                    .putString("channel_formats", updated)
                                    .apply()
                            }
                        }
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                // Automatic fallback (v1.2.64 + Batch A): if
                // playback fails while the audio-delay processor
                // or subtitle-delay renderer is in the chain,
                // rebuild once with the stock path at the same
                // position instead of showing an error. The
                // delay values are kept; re-applying from the
                // sheet re-enables them.
                if ((useDelayProcessor || useSubtitleDelayRenderer) &&
                    PlaybackRecovery.shouldDropDelayForError(
                        error.errorCode
                    )
                ) {
                    // 0 = error before playback started: leave -1 so
                    // the rebuild falls back to the resume point
                    // instead of restarting the title.
                    rebuildResumeMs =
                        runCatching { player.currentPosition }
                            .getOrDefault(0L).takeIf { it > 0L } ?: -1L
                    useDelayProcessor = false
                    useSubtitleDelayRenderer = false
                    errorText = null
                    isBuffering = true
                    return
                }
                // FFmpeg safety valve: a decoder error with the
                // extension enabled rebuilds once with extension
                // renderers OFF (MediaCodec only) at the same
                // spot. Network errors never take this path, so
                // normal recovery/buffering is untouched.
                if (useFfmpegFallback && decoderErrorCount == 0 &&
                    PlaybackRecovery.isDecoderError(error.errorCode)
                ) {
                    decoderErrorCount += 1
                    if (attemptRecovery("decoder")) return
                    rebuildResumeMs =
                        runCatching { player.currentPosition }
                            .getOrDefault(0L).takeIf { it > 0L } ?: -1L
                    useFfmpegFallback = false
                    errorText = null
                    isBuffering = true
                    return
                }
                if (useFfmpegFallback &&
                    PlaybackRecovery.isDecoderError(error.errorCode)
                ) {
                    // Second decoder error: now flip FFmpeg off.
                    rebuildResumeMs =
                        runCatching { player.currentPosition }
                            .getOrDefault(0L).takeIf { it > 0L } ?: -1L
                    useFfmpegFallback = false
                    errorText = null
                    isBuffering = true
                    return
                }
                // Bounded auto-recovery (Batch A): retry, flip
                // live format, backup server — then stop and
                // show the real error below. Never an endless
                // loop on the single connection.
                if (!localStoppedForHandoff && attemptRecovery("error")) {
                    return
                }
                isBuffering = false
                isPlaying = false
                PlayerHolder.isPlaying = false
                // Real error: HTTP status / DNS / timeout /
                // decoder, sanitized so credentials in the
                // stream URL can never reach the screen.
                var httpStatus: Int? = null
                var cause: Throwable? = error
                var depth = 0
                while (cause != null && depth < 6) {
                    if (cause is HttpDataSource
                            .InvalidResponseCodeException
                    ) {
                        httpStatus = cause.responseCode
                        break
                    }
                    cause = cause.cause
                    depth++
                }
                errorText = PlaybackRecovery.describeError(
                    errorCode = error.errorCode,
                    httpStatus = httpStatus,
                    causeName = error.cause?.javaClass?.simpleName
                        .orEmpty(),
                    causeMessage = error.cause?.message
                        ?: error.message,
                    isLocal = PlaybackRecovery.isLocalUrl(
                        activePlaybackUrl
                    ),
                    attemptsMade = recoveryAttempt,
                )
            }

            override fun onTracksChanged(newTracks: Tracks) {
                tracks = newTracks
                // Silent-title rescue: if the selected audio is
                // unsupported (or none selected) while a supported
                // track exists, force the supported one. Healthy
                // selection is untouched, so normal playback and
                // user track choices never change.
                runCatching {
                    val audioGroups = newTracks.groups.filter {
                        it.type == C.TRACK_TYPE_AUDIO
                    }
                    val flat = audioGroups.flatMap { group ->
                        (0 until group.length).map { i ->
                            Triple(group, i, group.getTrackFormat(i))
                        }
                    }
                    if (flat.isNotEmpty() &&
                        flat.none { (group, i, _) ->
                            group.isTrackSupported(i)
                        } && !audioUnsupportedHintShown
                    ) {
                        audioUnsupportedHintShown = true
                        gestureHint =
                            "This copy's audio format isn't " +
                                "supported — try another version"
                    }
                    val candidates = flat.mapIndexed { index, entry ->
                        val (group, i, format) = entry
                        PlaybackRecovery.AudioCandidate(
                            index = index,
                            supported = group.isTrackSupported(i),
                            selected = group.isTrackSelected(i),
                            language = format.language,
                            channelCount = format.channelCount,
                            isDefault = format.selectionFlags and
                                C.SELECTION_FLAG_DEFAULT != 0,
                        )
                    }
                    val rescue = PlaybackRecovery.audioRescueIndex(
                        candidates,
                        session.audioTrackLanguage.ifBlank {
                            settings.preferredAudioLanguage
                        },
                    )
                    if (rescue >= 0) {
                        val (group, i, _) = flat[rescue]
                        player.trackSelectionParameters =
                            player.trackSelectionParameters
                                .buildUpon()
                                .setTrackTypeDisabled(
                                    C.TRACK_TYPE_AUDIO, false,
                                )
                                .setOverrideForType(
                                    TrackSelectionOverride(
                                        group.mediaTrackGroup, i,
                                    ),
                                )
                                .build()
                        gestureHint =
                            "Audio switched to a supported track"
                    }
                }
                // Re-apply the episode-session track choices once
                // the new episode's tracks are known: match by
                // language, never by index (track order differs
                // per episode). Guard flag prevents a loop when
                // applying overrides re-fires this callback.
                if (!sessionTracksApplied &&
                    (session.audioTrackLanguage.isNotBlank() ||
                        session.subtitleTrackLanguage.isNotBlank())
                ) {
                    sessionTracksApplied = true
                    runCatching {
                        val builder = player.trackSelectionParameters.buildUpon()
                        fun applyChoice(type: Int, wanted: String) {
                            if (wanted.isBlank()) return
                            val entries = newTracks.groups
                                .filter { it.type == type }
                                .flatMap { group ->
                                    (0 until group.length)
                                        // Never re-apply an
                                        // unsupported track: it
                                        // would silence the title.
                                        .filter { group.isTrackSupported(it) }
                                        .map { i ->
                                            Triple(
                                                group, i,
                                                group.getTrackFormat(i)
                                                    .language,
                                            )
                                        }
                                }
                            val match = PlayerSession.matchTrackLanguage(
                                entries.map { it.third }, wanted,
                            )
                            if (match >= 0) {
                                val (group, index, _) = entries[match]
                                builder.setTrackTypeDisabled(type, false)
                                builder.setOverrideForType(
                                    TrackSelectionOverride(
                                        group.mediaTrackGroup, index,
                                    )
                                )
                            }
                        }
                        applyChoice(C.TRACK_TYPE_AUDIO, session.audioTrackLanguage)
                        if (!session.subtitlesOff &&
                            !(externalActive &&
                                externalCues.isNotEmpty())
                        ) {
                            applyChoice(
                                C.TRACK_TYPE_TEXT, session.subtitleTrackLanguage,
                            )
                        }
                        player.trackSelectionParameters = builder.build()
                    }
                }
            }
        }
        player.addListener(listener)
        val mediaItem = mediaItemFor(activePlaybackUrl)
        runCatching {
            // Host reuse: rebuild track parameters from DEFAULT
            // so the previous title's audio/text/quality
            // overrides, disabled types and max video size can
            // never leak into this title. Session/settings
            // preferences are then applied exactly as before.
            val builder = TrackSelectionParameters.DEFAULT.buildUpon()
            // Session track choices outrank settings preferences
            // for this series/title; settings remain the default
            // for everything else.
            val audioLang = session.audioTrackLanguage
                .ifBlank { settings.preferredAudioLanguage }
            if (audioLang.isNotBlank()) {
                builder.setPreferredAudioLanguage(audioLang)
            }
            val textLang = session.subtitleTrackLanguage
                .ifBlank { settings.preferredSubtitleLanguage }
            // Player rebuilds (delay crossing zero, decoder
            // fallback) must not resurrect embedded text under
            // the overlay subtitle.
            val externalShowing = externalActive &&
                externalCues.isNotEmpty()
            if (textLang.isNotBlank() && !externalShowing) {
                builder.setPreferredTextLanguage(textLang)
            }
            if (session.subtitlesOff || externalShowing) {
                builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            }
            player.trackSelectionParameters = builder.build()
        }
        player.setMediaItem(mediaItem)
        // Single playback owner (v1.2.98): if this title is
        // casting (or adoption is being verified), the phone
        // player must not prepare/autoplay — that consumed the
        // max-1 connection and played unsynced alongside the
        // TV. It prepares when the cast ends (poll/stop paths).
        val gateDecision = CastGate.localStart(
            castIdentity,
            pendingNav = pendingDlnaEpisodeNav ||
                pendingCastNextEpisode,
        )
        val castOwnsPlayback =
            gateDecision != CastGate.LocalStart.ALLOW ||
                pendingCastNextEpisode ||
                (DlnaRelay.castDevice != null &&
                    DlnaRelay.castState !=
                    DlnaRelay.CastState.IDLE &&
                    DlnaRelay.castState !=
                    DlnaRelay.CastState.STOPPING)
        if (!castOwnsPlayback) player.prepare()
        // Session speed applied unconditionally: on a reused
        // player the previous title's 1.5x must not leak into
        // a title whose session speed is 1x. Volume likewise
        // (sleep-timer fade may have left it lowered).
        player.setPlaybackSpeed(if (isLive) 1f else speed)
        player.volume = 1f
        // Rebuild position (audit v1.2.83): explicit capture wins
        // once and is consumed; a buffer/UA/headers rebuild resumes
        // at the ticker's current position, not the title's
        // original resume point; a paused player stays paused.
        val startMs = RebuildPosition.startMs(
            explicitResumeMs = rebuildResumeMs,
            lastKnownPositionMs = positionMs,
            requestResumeMs = request.resumePositionMs,
            isLive = isLive,
        )
        rebuildResumeMs = -1L
        if (startMs > 0) exactPhoneSeekTo(startMs)
        player.playWhenReady =
            if (castOwnsPlayback) false
            else lastPlayWhenReady ?: true
        onRecordHistory()
        onDispose {
            val (pos, dur) = currentPersistProgress()
            saveContinueState.value(pos, dur)
            player.removeListener(listener)
            PlayerHolder.reset()
            activity?.clearAutoPipParams()
        }
    }

    // Background audio (Batch B, opt-in): attach this player to
    // the MediaSession foreground service so minimizing /
    // locking keeps audio with notification, lock-screen and
    // Bluetooth controls. Detached while casting (TV owns
    // playback) and on dispose (leaving the player stops).
    val zapState = rememberUpdatedState(onZap)
    val episodeNavState = rememberUpdatedState(onEpisodeNav)
    DisposableEffect(
        player, settings.backgroundAudio, dlnaDevice, castActive,
        request.url, request.episodeIndex,
    ) {
        if (settings.backgroundAudio && dlnaDevice == null &&
            !castActive
        ) {
            val next: (() -> Unit)? = when {
                request.type == ContentType.LIVE ->
                    ({ zapState.value(1) })
                request.episodes.isNotEmpty() ->
                    ({ episodeNavState.value(1) })
                else -> null
            }
            val previous: (() -> Unit)? = when {
                request.type == ContentType.LIVE ->
                    ({ zapState.value(-1) })
                request.episodes.isNotEmpty() ->
                    ({ episodeNavState.value(-1) })
                else -> null
            }
            val attachGeneration =
                BackgroundAudio.attach(context, player, next, previous)
            onDispose {
                BackgroundAudio.detach(context, player, attachGeneration)
            }
        } else {
            onDispose { }
        }
    }

    // PiP lifecycle gate: active only while this screen is composed.
    DisposableEffect(Unit) {
        PlayerHolder.playerActive = true
        PlayerHolder.isPlaying = false
        // Background audio (opt-in) replaces auto-PiP:
        // leaving the app keeps listening instead.
        PlayerHolder.autoPipEnabled =
            settings.autoPip && !settings.backgroundAudio
        onDispose {
            PlayerHolder.reset()
            activity?.clearAutoPipParams()
        }
    }

    // Pause-on-background (structural phase): without background
    // audio or a cast owning playback, ON_STOP pauses the local
    // player instead of letting audio run behind other apps;
    // ON_START resumes only if WE paused it. PiP never fires
    // ON_STOP, split-screen is ON_PAUSE — both keep playing.
    var pausedForBackground by remember { mutableStateOf(false) }
    val bgAudioState = rememberUpdatedState(settings.backgroundAudio)
    val castOwnerState = rememberUpdatedState(
        CastOwnership.owner(dlnaDevice != null, castActive),
    )
    DisposableEffect(player) {
        val owner = activity as? androidx.lifecycle.LifecycleOwner
        val observer = androidx.lifecycle.LifecycleEventObserver {
                _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    if (!bgAudioState.value &&
                        castOwnerState.value ==
                        CastOwnership.Owner.PHONE &&
                        player.playWhenReady
                    ) {
                        // Buffering/recovery has isPlaying=false
                        // but would start audio in background.
                        pausedForBackground = true
                        player.pause()
                    }
                }
                androidx.lifecycle.Lifecycle.Event.ON_START -> {
                    if (pausedForBackground) {
                        pausedForBackground = false
                        player.play()
                    }
                }
                else -> Unit
            }
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }

    // Live EPG now/next for the overlay + live-edge bar.
    LaunchedEffect(request.itemId, request.type) {
        epgPrograms = if (request.type == ContentType.LIVE && !request.isCatchup) {
            runCatching { onFetchEpg(request.itemId) }.getOrDefault(emptyList())
        } else emptyList()
    }

    // Skip Intro / Next Episode timestamps (v1.2.19): series IMDb ID via
    // the existing Cinemeta chain, then TheIntroDB/IntroDB per episode.
    // Validated against the server episode duration here and again
    // against the real player duration when rendering the buttons.
    LaunchedEffect(request.url, settings.skipSegmentsEnabled) {
        skipSegments = null
        if (!settings.skipSegmentsEnabled) return@LaunchedEffect
        val episode = request.episodes.getOrNull(request.episodeIndex)
            ?: return@LaunchedEffect
        if (request.type != ContentType.SERIES || request.seriesName.isBlank()) {
            return@LaunchedEffect
        }
        val seriesItem = StreamItem(
            id = request.seriesId,
            name = request.seriesName,
            icon = request.icon,
            type = ContentType.SERIES,
            releaseDate = request.seriesReleaseDate,
        )
        val imdbId = runCatching { ImdbRatings.ensureImdbId(seriesItem) }
            .getOrNull() ?: return@LaunchedEffect
        skipSegments = runCatching {
            SkipSegments.fetch(
                imdbId = imdbId,
                season = episode.season,
                episode = episode.episodeNum,
                durationMs = episode.durationSecs * 1000L,
            )
        }.getOrNull()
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
                            layoutInDisplayCutoutMode =
                                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                        }
                    }
                }
            }
        }
    }

    // Keep screen on + auto-PiP flags
    DisposableEffect(
        settings.keepScreenOn, settings.autoPip,
        settings.backgroundAudio,
    ) {
        // Background audio (opt-in) replaces auto-PiP:
        // leaving the app keeps listening instead.
        PlayerHolder.autoPipEnabled =
            settings.autoPip && !settings.backgroundAudio
        if (settings.keepScreenOn) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Position polling + periodic continue-watching saves + PiP
    // detection. State writes are change-gated: writing position/
    // duration/buffered/PiP every 250ms recomposed this huge
    // screen four times a second even with controls hidden,
    // stealing CPU from decoding/buffering. Visible controls
    // still update at 250ms (smooth seek bar); hidden controls
    // update position about once a second (skip-intro/next/
    // auto-next/save logic unchanged), buffered only on big
    // moves, duration/PiP only when they actually change.
    LaunchedEffect(player) {
        var tick = 0
        while (true) {
            delay(250)
            tick++
            if (lastPlayWhenReady != player.playWhenReady) {
                lastPlayWhenReady = player.playWhenReady
            }
            val controlsVisible = showControls && !locked && !inPip
            // Exact Skip Intro/Next Episode buttons appear with
            // controls hidden: keep 250ms position while segment
            // data exists so boundaries stay exact.
            val segmentWatch = settings.skipSegmentsEnabled &&
                skipSegments != null
            fun publishPosition(newPos: Long) {
                if (scrubbing || newPos == positionMs) return
                if (controlsVisible || segmentWatch || newPos == 0L ||
                    kotlin.math.abs(newPos - positionMs) >= 900L
                ) {
                    positionMs = newPos
                }
            }
            fun publishDuration(newDur: Long) {
                if (newDur > 0L && newDur != durationMs) {
                    durationMs = newDur
                }
            }
            if (dlnaActiveState.value) {
                // TV is playing: its polled progress (below) is
                // persisted; never overwrite it with the paused
                // local player's stale position.
            } else if (castActiveState.value) {
                // TV is the playing device: track + persist ITS
                // progress, never the paused local player's.
                val session = CastSupport.currentSession(context)
                val castPos = session?.let {
                    CastSupport.positionMs(it)
                } ?: 0L
                val castDur = session?.let {
                    CastSupport.durationMs(it)
                } ?: 0L
                if (castPos > 0L) publishPosition(castPos)
                publishDuration(castDur)
                if (tick % 20 == 0 && castPos > 0L &&
                    !castMismatchState.value
                ) {
                    saveContinueState.value(
                        castPos,
                        CastSupport.persistDurationMs(
                            castActive = true,
                            localDurationMs = durationMs,
                            castDurationMs = castDur,
                        ),
                    )
                }
            } else {
                publishPosition(
                    player.currentPosition.coerceAtLeast(0)
                )
                publishDuration(player.duration.coerceAtLeast(0))
                if (tick % 20 == 0) {
                    saveContinueState.value(
                        player.currentPosition, player.duration,
                    )
                }
            }
            val newBuffered =
                player.bufferedPosition.coerceAtLeast(0)
            if (newBuffered != bufferedMs &&
                (controlsVisible ||
                    kotlin.math.abs(newBuffered - bufferedMs) >= 5_000L)
            ) {
                bufferedMs = newBuffered
            }
            val newInPip =
                activity?.isInPictureInPictureMode == true
            if (newInPip != inPip) inPip = newInPip
        }
    }

    // One subtitle source only: while overlay cues are active the
    // embedded text track stays disabled AND its SubtitleView is
    // hidden, so the same line can never render twice (overlay +
    // embedded) after a track/session re-apply.
    LaunchedEffect(externalActive, externalCues.isNotEmpty()) {
        if (externalActive && externalCues.isNotEmpty()) {
            runCatching {
                player.trackSelectionParameters =
                    player.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        .build()
            }
            playerViewRef?.subtitleView?.visibility =
                android.view.View.GONE
        } else {
            playerViewRef?.subtitleView?.visibility =
                android.view.View.VISIBLE
        }
    }

    // External-subtitle cue ticker: only while overlay cues
    // exist, reads the playhead 10x/s and writes state only
    // when the visible line actually changes.
    LaunchedEffect(externalCues, externalActive, subtitleDelayMs) {
        if (externalCues.isEmpty() || !externalActive) {
            externalCueText = ""
            return@LaunchedEffect
        }
        while (true) {
            val pos = runCatching { player.currentPosition }
                .getOrDefault(0L)
            val text = ExternalSubtitles.activeText(
                externalCues, pos, subtitleDelayMs,
            )
            if (text != externalCueText) externalCueText = text
            delay(100L)
        }
    }

    // Stall watchdog (Batch A): continuous buffering past the
    // threshold is a stall, not "loading forever". One timer
    // per buffering episode — no polling, no main-thread scans,
    // nothing runs while playback is healthy. Bounded recovery
    // steps run; when they are exhausted the real stall error
    // shows and the connection is released.
    LaunchedEffect(
        isBuffering, activePlaybackUrl, recoveryAttempt,
        localStoppedForHandoff, dlnaDevice, castActive,
        seekGeneration,
    ) {
        if (!isBuffering || localStoppedForHandoff ||
            dlnaDevice != null || castActive || errorText != null
        ) {
            return@LaunchedEffect
        }
        val threshold = PlaybackRecovery.stallThresholdMs(
            recoveryAttempt, hasPlayedThisTitle,
        )
        val cap = PlaybackRecovery.stallCapMs(
            recoveryAttempt, hasPlayedThisTitle,
        )
        // Progress-aware: poll buffered/position once a second
        // (only while buffering) and reset the stall clock
        // whenever bytes are still arriving. Reloading a
        // slow-but-progressing load discards the buffer and
        // restarts the connection — the v1.2.138 watchdog did
        // exactly that at 15s on first load.
        var lastBuffered = runCatching {
            player.bufferedPosition
        }.getOrDefault(0L)
        var lastPosition = runCatching {
            player.currentPosition
        }.getOrDefault(0L)
        var msSinceProgress = 0L
        var totalBufferingMs = 0L
        while (isBuffering && !localStoppedForHandoff &&
            dlnaDevice == null && !castActive &&
            errorText == null && player.playWhenReady &&
            !PlaybackRecovery.stallDeclared(
                msSinceProgress, threshold, totalBufferingMs, cap,
            )
        ) {
            delay(1_000L)
            totalBufferingMs += 1_000L
            val buffered = runCatching {
                player.bufferedPosition
            }.getOrDefault(lastBuffered)
            val position = runCatching {
                player.currentPosition
            }.getOrDefault(lastPosition)
            if (PlaybackRecovery.bufferingProgress(
                    lastBuffered, buffered,
                    lastPosition, position,
                )
            ) {
                msSinceProgress = 0L
            } else {
                msSinceProgress += 1_000L
            }
            // Previous-sample baseline, never the maximum:
            // after a seek bufferedPosition resets lower, and
            // a max baseline counted arriving bytes as no
            // progress until they passed the pre-seek peak.
            lastBuffered = buffered
            lastPosition = position
        }
        if (!isBuffering || localStoppedForHandoff ||
            dlnaDevice != null || castActive || errorText != null ||
            !player.playWhenReady
        ) {
            return@LaunchedEffect
        }
        if (!attemptRecovery("stall")) {
            isBuffering = false
            isPlaying = false
            PlayerHolder.isPlaying = false
            errorText = PlaybackRecovery.stallError(
                recoveryAttempt, threshold,
            )
            runCatching { player.stop() }
        }
    }

    // Stable playback earns a fresh recovery budget: 30s of
    // continuous playing resets the incident counter, so a
    // later, unrelated stall gets its own bounded steps.
    LaunchedEffect(isPlaying, activePlaybackUrl) {
        if (!isPlaying || recoveryAttempt == 0) return@LaunchedEffect
        delay(30_000L)
        if (player.isPlaying) recoveryAttempt = 0
    }

    // Stats v2 counters: dropped frames + bandwidth estimate.
    // Written only while stats/info are visible, so the
    // callbacks cost nothing during normal playback.
    DisposableEffect(player) {
        val analytics = object : AnalyticsListener {
            override fun onDroppedVideoFrames(
                eventTime: AnalyticsListener.EventTime,
                droppedFrames: Int,
                elapsedMs: Long,
            ) {
                if (statsOn || showInfoDialog) {
                    droppedFramesTotal += droppedFrames
                }
            }

            override fun onBandwidthEstimate(
                eventTime: AnalyticsListener.EventTime,
                totalLoadTimeMs: Int,
                totalBytesLoaded: Long,
                bitrateEstimate: Long,
            ) {
                if (statsOn || showInfoDialog) {
                    bandwidthKbps = (bitrateEstimate / 1000L).toInt()
                }
            }
        }
        player.addAnalyticsListener(analytics)
        onDispose { player.removeAnalyticsListener(analytics) }
    }

    // Subtitle auto-apply on next episode (Batch A): when the
    // user applied an online subtitle in this series, search
    // the same language for THIS episode and apply the best
    // result. One bounded attempt per episode, after playback
    // has had a moment to start; failure is a quiet hint, never
    // an error over the video. Off/embedded choice clears the
    // intent in the track sheet.
    LaunchedEffect(request.url) {
        if (!session.autoApplySubtitles || session.subtitlesOff ||
            request.type != ContentType.SERIES ||
            request.episodes.isEmpty() || subtitleAutoAttempted ||
            appliedSubtitleUri.isNotBlank()
        ) {
            return@LaunchedEffect
        }
        subtitleAutoAttempted = true
        delay(2_000L)
        if (localStoppedForHandoff || dlnaDevice != null || castActive) {
            return@LaunchedEffect
        }
        val episode = request.episodes.getOrNull(request.episodeIndex)
        val language = session.subtitleLanguage
            .ifBlank { settings.preferredSubtitleLanguage }
            .ifBlank { "ar" }
        val applied = runCatching {
            val item = StreamItem(
                id = request.seriesId.ifBlank { request.itemId },
                name = request.seriesName.ifBlank {
                    request.title.substringBefore(" —")
                },
                icon = request.icon,
                type = request.type,
                releaseDate = request.seriesReleaseDate,
            )
            val imdbId = runCatching {
                ImdbRatings.ensureImdbId(item)
            }.getOrNull()
            val results = SubtitleSearch.search(
                title = item.name,
                language = language,
                imdbId = imdbId,
                season = episode?.season,
                episode = episode?.episodeNum,
            )
            val best = results.firstOrNull() ?: return@runCatching false
            // Applying is overlay-only now (no media-item
            // reload, no rebuffer), so it can land as soon as
            // the search returns — no stable-buffer wait.
            if (localStoppedForHandoff || dlnaDevice != null ||
                castActive
            ) {
                return@runCatching false
            }
            applyOnlineSubtitle(best)
        }.getOrDefault(false)
        gestureHint = if (applied) {
            "Subtitles applied for this episode"
        } else {
            "Couldn't auto-load subtitles for this episode"
        }
    }

    // DLNA progress poll: track + persist the TV's position every
    // 5s (same cadence as Chromecast), so exiting, backgrounding
    // or the app dying mid-cast keeps the real resume spot.
    LaunchedEffect(dlnaDevice) {
        val device = dlnaDevice ?: return@LaunchedEffect
        var terminalPolls = 0
        var tick = 0
        while (true) {
            delay(5_000L)
            tick++
            val pollToken = castTokenState.value
            if (pollToken != null &&
                !CastGate.isCurrent(pollToken)
            ) {
                // Newer cast/phone claim owns playback; this
                // stale poll must not save, stop or resume.
                dlnaDevice = null
                break
            }
            // Cast ended outside this screen (quit on the TV,
            // notification Stop): the service cleared the relay.
            // Phone takes over at the exact ended spot — before
            // v1.2.98 the controls stayed routed to the dead TV
            // session and the phone title could not be controlled.
            val endedExternally = DlnaRelay.castDevice == null
            // Transport check every 10s here (the foreground
            // service checks every 5s and is the authority);
            // position poll stays 5s. Light polling only —
            // casting must never cost phone smoothness.
            if (!endedExternally && tick % 2 == 0) {
                val transport = runCatching {
                    Dlna.transportState(device)
                }.getOrNull()
                if (transport != null &&
                    DlnaRelay.isTerminalTransport(transport)
                ) {
                    terminalPolls++
                } else if (transport != null) {
                    terminalPolls = 0
                    if (DlnaRelay.isLiveTransport(transport)) {
                        DlnaRelay.markCastLive()
                    }
                }
                if (transport == null ||
                    !DlnaRelay.externalStopConfirmed(
                        transport, terminalPolls,
                    )
                ) {
                    // still casting; fall through to progress poll
                } else {
                    DlnaRelay.stop(preserveEnded = true)
                    DlnaCastService.stop(context)
                }
            }
            if (DlnaRelay.castDevice == null) {
                val mismatch = dlnaMismatchState.value ||
                    (DlnaRelay.endedTitle.isNotBlank() &&
                        DlnaRelay.endedTitle != request.title)
                val castPos = DlnaRelay.endedPositionMs
                    .takeIf {
                        it > 0L &&
                            DlnaRelay.endedTitle == request.title
                    } ?: dlnaPositionMs
                val dur = DlnaRelay.endedDurationMs
                    .coerceAtLeast(dlnaDurationMs)
                releaseCast(pollToken)
                dlnaDevice = null
                dlnaTitleMismatch = false
                dlnaStatus = "Casting ended — back on your phone"
                if (!mismatch && !isLive && castPos > 0L) {
                    saveContinueState.value(castPos, dur)
                }
                val ownPos = if (mismatch) {
                    request.resumePositionMs
                } else {
                    castPos
                }
                player.prepare()
                if (!isLive && ownPos > 0L) exactPhoneSeekTo(ownPos)
                player.play()
                break
            }
            val (pos, dur) = runCatching {
                Dlna.effectivePositionInfo(device)
            }.getOrNull() ?: continue
            if (pos > 0L) {
                DlnaRelay.lastPositionMs = pos
                if (!dlnaSeekBusy) {
                    dlnaPositionMs = pos
                    if (!scrubbing && !dlnaMismatchState.value) {
                        positionMs = pos
                    }
                }
            }
            if (dur > 0L) {
                dlnaDurationMs = dur
                if (!dlnaMismatchState.value) durationMs = dur
                DlnaRelay.lastDurationMs = dur
            }
            if (!isLive && pos > 0L &&
                !dlnaMismatchState.value
            ) {
                saveContinueState.value(
                    pos, dur.coerceAtLeast(lastDurationState.value),
                )
            }
        }
    }

    // Equalizer on the player's audio session (created lazily, released with player).
    DisposableEffect(player) {
        onDispose {
            runCatching { equalizer?.release() }
            equalizer = null
            runCatching { loudness?.release() }
            loudness = null
        }
    }

    // Persisted EQ preset + dialogue boost: applied when the audio
    // session exists (tracks known), restored every title/episode.
    LaunchedEffect(
        player, tracks, eqPreset, dialogueBoost,
        player.audioSessionId,
    ) {
        if (tracks == null || player.audioSessionId == 0) {
            return@LaunchedEffect
        }
        runCatching {
            if (eqPreset == "Off") {
                equalizer?.enabled = false
            } else {
                if (equalizer == null) {
                    equalizer = android.media.audiofx.Equalizer(
                        0, player.audioSessionId,
                    )
                }
                val eq = equalizer ?: return@runCatching
                val index = (0 until eq.numberOfPresets).firstOrNull {
                    eq.getPresetName(it.toShort()) == eqPreset
                }
                if (index != null) {
                    eq.usePreset(index.toShort())
                    eq.enabled = true
                }
            }
            if (dialogueBoost) {
                if (loudness == null) {
                    loudness = android.media.audiofx.LoudnessEnhancer(
                        player.audioSessionId,
                    )
                }
                loudness?.setTargetGain(MediumLater.DIALOGUE_BOOST_MB)
                loudness?.enabled = true
            } else {
                loudness?.enabled = false
            }
        }
    }

    // Frame-rate matching (opt-in): display mode = exact multiple
    // of the video fps while playing; restore the user's refresh
    // setting when leaving the player / turning it off.
    LaunchedEffect(tracks, settings.matchFrameRate) {
        val act = activity ?: return@LaunchedEffect
        if (settings.matchFrameRate) {
            val fps = player.videoFormat?.frameRate ?: 0f
            if (fps > 0f) RefreshRate.applyForFps(act, fps)
        }
    }
    DisposableEffect(settings.matchFrameRate) {
        onDispose {
            if (settings.matchFrameRate) {
                activity?.let {
                    RefreshRate.apply(it, settings.refreshRate)
                }
            }
        }
    }

    // PiP remote actions receiver (-10s / play-pause / +10s).
    DisposableEffect(player) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.getIntExtra(PIP_EXTRA, 0)) {
                    1 -> transportSeekBy(-10_000L)
                    2 -> if (player.isPlaying) player.pause()
                        else player.play()
                    3 -> transportSeekBy(10_000L)
                }
            }
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(
                    receiver, IntentFilter(PIP_ACTION),
                    Context.RECEIVER_NOT_EXPORTED,
                )
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(
                    receiver, IntentFilter(PIP_ACTION),
                )
            }
        }
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    // Auto-PiP: register params ahead of leaving (Android 12+ auto-enter),
    // ONLY while actively playing with the setting on. Paused/ended/error
    // or setting-off immediately disarms auto-enter.
    LaunchedEffect(
        isPlaying, settings.autoPip, settings.backgroundAudio,
        tracks, errorText, playbackEnded,
    ) {
        val act = activity ?: return@LaunchedEffect
        PlayerHolder.playerActive = true
        PlayerHolder.isPlaying = isPlaying && !playbackEnded && errorText == null
        // Background audio (opt-in) replaces auto-PiP:
        // leaving the app keeps listening instead.
        PlayerHolder.autoPipEnabled =
            settings.autoPip && !settings.backgroundAudio
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val eligible = CatalogQuery.shouldAutoPip(
                playerActive = true,
                isPlaying = PlayerHolder.isPlaying,
                autoPipEnabled = settings.autoPip &&
                    !settings.backgroundAudio,
                alreadyInPip = false,
            )
            runCatching {
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(pipAspectRatio(player))
                    .setActions(
                        pipRemoteActions(
                            context, isPlaying,
                            request.type == ContentType.LIVE &&
                                !request.isCatchup,
                        )
                    )
                    .setAutoEnterEnabled(eligible)
                    .build()
                PlayerHolder.pipParams = params
                act.setPictureInPictureParams(params)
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
    LaunchedEffect(autoNextCountdown) {
        if (autoNextCountdown > 0) {
            delay(1000)
            if (autoNextCountdown > 0) autoNextCountdown -= 1
        } else if (autoNextCountdown == 0) {
            autoNextCountdown = -1
            navEpisode(1)
        }
    }
    LaunchedEffect(sleepEndsAt) {
        if (sleepEndsAt <= 0) return@LaunchedEffect
        val wait = sleepEndsAt - System.currentTimeMillis()
        if (wait > 0) delay(wait)
        if (sleepEndsAt > 0 && System.currentTimeMillis() >= sleepEndsAt) {
            // Fade out then pause.
            val original = player.volume
            var step = 10
            while (step > 0) {
                player.volume = original * step / 10f
                delay(200)
                step--
            }
            player.pause()
            player.volume = original
            sleepEndsAt = 0
            gestureHint = "Sleep timer: paused"
            showControls = true
        }
    }
    LaunchedEffect(gestureHint) {
        if (gestureHint != null) {
            delay(900)
            gestureHint = null
        }
    }
    LaunchedEffect(aspectToast) {
        if (aspectToast != null) {
            delay(1500)
            aspectToast = null
        }
    }

    // ---- Watch Together sync (v1.2.63) ----
    // Host-authoritative, scheduled resume, pause-on-buffer, hard
    // seek only on >0.5s drift. NO playback-speed correction.
    val wtIdentity = remember(request.url, durationMs) {
        val episode = request.episodes.getOrNull(request.episodeIndex)
        val baseTitle = request.seriesName.ifBlank {
            request.title.substringBefore(" —")
        }
        WatchTogether.Identity(
            title = baseTitle,
            canonicalTitle = SubtitleSearch.cleanTitle(baseTitle),
            year = CatalogQuery.yearOf(
                StreamItem(
                    id = request.itemId, name = baseTitle,
                    type = request.type,
                    releaseDate = request.seriesReleaseDate,
                )
            ),
            type = request.type.name,
            season = episode?.season,
            episode = episode?.episodeNum,
            runtimeSecs = (durationMs / 1000L).coerceAtLeast(0L),
            aliases = listOf(request.title, baseTitle).distinct(),
        )
    }
    var wtSeq by remember { mutableLongStateOf(0L) }
    fun wtBroadcastState(scheduledResume: Boolean = false) {
        if (!WatchTogetherSession.active || !wtSession.isHost) return
        val now = System.currentTimeMillis()
        // Epoch-based seq: monotonic across episode/player recreation.
        wtSeq = maxOf(wtSeq + 1, now)
        WatchTogetherSession.send(
            WatchTogether.Message(
                kind = "state",
                memberId = WatchTogetherSession.memberId,
                memberName = "Host",
                isHost = true,
                identity = wtIdentity,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                playing = player.isPlaying || scheduledResume,
                executeAtHostMs = if (scheduledResume) now + 1_500L else now,
                scheduledPauseAtHostMs =
                    wtSession.scheduledPauseAtLocalMs,
                sentAtHostMs = now,
                seq = wtSeq,
            )
        )
    }
    // Host: periodic state + immediate state on play/pause.
    LaunchedEffect(wtSession.code, wtSession.isHost, wtSession.connected) {
        if (!WatchTogetherSession.active || !wtSession.isHost) {
            return@LaunchedEffect
        }
        while (true) {
            wtBroadcastState()
            delay(2_000)
        }
    }
    LaunchedEffect(isPlaying) {
        if (WatchTogetherSession.active && wtSession.isHost) {
            wtBroadcastState(scheduledResume = isPlaying)
        }
    }
    // Guest: apply host state, auto-switching title/episode when
    // the host moves (resolved from this device's own catalog /
    // account; ambiguous matches never switch silently).
    var wtAppliedSeq by remember { mutableLongStateOf(-1L) }
    var wtSwitchAttempted by remember {
        mutableStateOf<Set<String>>(emptySet())
    }
    LaunchedEffect(wtSession.lastHostState?.seq) {
        val host = wtSession.lastHostState ?: return@LaunchedEffect
        if (!WatchTogetherSession.active || wtSession.isHost) {
            return@LaunchedEffect
        }
        if (host.seq == wtAppliedSeq) return@LaunchedEffect
        wtAppliedSeq = host.seq
        val nowLocal = System.currentTimeMillis()
        // Shared-clock offset estimate from host send time.
        val offsetMs = host.sentAtHostMs - nowLocal
        val executeLocalMs = host.executeAtHostMs - offsetMs
        val waitMs = (executeLocalMs - nowLocal).coerceIn(0L, 5_000L)
        // Host position projected to now, so transit lag does not
        // eat the ~0.5s drift budget. No speed correction, ever.
        val hostPositionNow = WatchTogether.projectedHostPosition(
            hostPositionMs = host.positionMs,
            hostPlaying = host.playing,
            executeAtLocalMs = executeLocalMs,
            nowLocalMs = nowLocal,
        )
        when (
            WatchTogether.guestSwitchDecision(
                guest = wtIdentity,
                host = host.identity,
                attemptedIdentityKeys = wtSwitchAttempted,
            )
        ) {
            WatchTogether.GuestSwitch.SWITCH -> {
                val identity = host.identity ?: return@LaunchedEffect
                val key = WatchTogether.identityKey(identity)
                wtSwitchAttempted = wtSwitchAttempted + key
                gestureHint = "Host moved — switching to match…"
                player.pause()
                val switched = runCatching {
                    onWatchTogetherSwitch(
                        identity, request, hostPositionNow,
                    )
                }.getOrNull()
                // Host may have moved again while resolving: only
                // switch if this identity is still the latest.
                val latest = WatchTogetherSession.state.value
                    .lastHostState?.identity
                if (switched != null && latest != null &&
                    WatchTogether.identityKey(latest) == key &&
                    switched.url.isNotBlank() &&
                    switched.url != activePlaybackUrl
                ) {
                    onPlayRequest(switched)
                } else if (switched == null) {
                    gestureHint = "Host moved to another title/episode " +
                        "that couldn't be matched safely in your catalog"
                }
                return@LaunchedEffect
            }
            WatchTogether.GuestSwitch.ALREADY_TRIED ->
                return@LaunchedEffect
            WatchTogether.GuestSwitch.NONE -> Unit
        }
        when (
            WatchTogether.syncDecision(
                guestPositionMs = player.currentPosition,
                guestPlaying = player.isPlaying,
                hostPositionMs = hostPositionNow,
                hostPlaying = host.playing,
            )
        ) {
            WatchTogether.SyncAction.PAUSE -> player.pause()
            WatchTogether.SyncAction.HARD_SEEK -> {
                exactPhoneSeekTo(hostPositionNow, toleranceMs = 0L)
            }
            WatchTogether.SyncAction.SCHEDULED_RESUME -> {
                // Pre-buffer paused at the future host position, then
                // start together at the scheduled moment.
                player.pause()
                exactPhoneSeekTo(
                    WatchTogether.scheduledSeekTarget(
                        hostPositionNow, waitMs,
                    ),
                    toleranceMs = 0L,
                )
                if (waitMs > 0) delay(waitMs)
                player.play()
            }
            WatchTogether.SyncAction.NONE -> Unit
        }
    }
    // Buffering: guest tells room; host pauses room, then scheduled
    // resume for everyone when the guest is ready again.
    var wtWasBuffering by remember { mutableStateOf(false) }
    LaunchedEffect(isBuffering, wtSession.code) {
        if (!WatchTogetherSession.active || wtSession.isHost) {
            return@LaunchedEffect
        }
        if (isBuffering && !wtWasBuffering) {
            wtWasBuffering = true
            WatchTogetherSession.send(
                WatchTogether.Message(
                    kind = "buffering",
                    memberId = WatchTogetherSession.memberId,
                    memberName = "Guest",
                    sentAtHostMs = System.currentTimeMillis(),
                )
            )
        } else if (!isBuffering && wtWasBuffering) {
            wtWasBuffering = false
            WatchTogetherSession.send(
                WatchTogether.Message(
                    kind = "ready",
                    memberId = WatchTogetherSession.memberId,
                    memberName = "Guest",
                    sentAtHostMs = System.currentTimeMillis(),
                )
            )
        }
    }
    // Scheduled room pause (Room options): host sets it, the
    // schedule rides every host state, and BOTH sides pause
    // locally at the agreed moment -- no waiting for a state
    // round-trip, so the pause lands together. Host then
    // clears it and broadcasts the paused state; guests also
    // follow that state, so an old client still pauses.
    LaunchedEffect(wtSession.scheduledPauseAtLocalMs) {
        val atMs = wtSession.scheduledPauseAtLocalMs
        if (!WatchTogetherSession.active) return@LaunchedEffect
        // Set AND cancel both go out immediately, not on the
        // next 2s periodic state.
        if (wtSession.isHost) wtBroadcastState()
        if (atMs <= 0L) return@LaunchedEffect
        val waitMs = atMs - System.currentTimeMillis()
        if (waitMs > 0) delay(waitMs)
        // Still the same schedule (not cancelled/replaced)?
        if (WatchTogetherSession.state.value
                .scheduledPauseAtLocalMs != atMs
        ) {
            return@LaunchedEffect
        }
        if (player.isPlaying) player.pause()
        gestureHint = "Watch Together: scheduled pause"
        if (wtSession.isHost) {
            WatchTogetherSession.setScheduledPause(0L)
            wtBroadcastState()
        }
    }
    var wtHostPausedForBuffer by remember { mutableStateOf(false) }
    LaunchedEffect(wtSession.roomPausedForBuffering) {
        if (!WatchTogetherSession.active || !wtSession.isHost) {
            return@LaunchedEffect
        }
        if (wtSession.roomPausedForBuffering && player.isPlaying) {
            wtHostPausedForBuffer = true
            player.pause()
            gestureHint = "Watch Together: paused, a member is buffering"
            wtBroadcastState()
        } else if (!wtSession.roomPausedForBuffering &&
            wtHostPausedForBuffer
        ) {
            wtHostPausedForBuffer = false
            wtBroadcastState(scheduledResume = true)
            delay(1_500)
            player.play()
        }
    }

    val audioManager = remember {
        context.getSystemService(android.content.Context.AUDIO_SERVICE) as AudioManager
    }

    val subtitleLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            val name = uri.lastPathSegment?.lowercase().orEmpty()
            val mime = when {
                name.endsWith(".vtt") -> MimeTypes.TEXT_VTT
                name.endsWith(".ass") || name.endsWith(".ssa") -> MimeTypes.TEXT_SSA
                else -> MimeTypes.APPLICATION_SUBRIP
            }
            // Parse to overlay cues off-main; the stream, its
            // buffer and the max-1 connection are untouched.
            // A file is episode-specific, so online auto-apply
            // turns off.
            val format = when (mime) {
                MimeTypes.TEXT_VTT -> "vtt"
                MimeTypes.TEXT_SSA -> "ass"
                else -> "srt"
            }
            playerScope.launch {
                val cues = runCatching {
                    kotlinx.coroutines.withContext(
                        kotlinx.coroutines.Dispatchers.IO,
                    ) {
                        val bytes = context.contentResolver
                            .openInputStream(uri)?.use { input ->
                                val out =
                                    java.io.ByteArrayOutputStream()
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    val read = input.read(buffer)
                                    if (read < 0) break
                                    out.write(buffer, 0, read)
                                    if (out.size() > 5_000_000) {
                                        break
                                    }
                                }
                                if (out.size() > 5_000_000) {
                                    ByteArray(0)
                                } else {
                                    out.toByteArray()
                                }
                            } ?: ByteArray(0)
                        ExternalSubtitles.parse(bytes, format)
                    }
                }.getOrDefault(emptyList())
                if (cues.isEmpty()) {
                    gestureHint = "Couldn't read that subtitle file"
                    return@launch
                }
                appliedSubtitleUri = uri.toString()
                appliedSubtitleMime = mime
                appliedSubtitleLanguage =
                    settings.preferredSubtitleLanguage.ifBlank { "und" }
                appliedSubtitleLabel = uri.lastPathSegment
                    ?.substringAfterLast('/')
                    ?.takeIf { it.isNotBlank() }
                    ?: "Subtitle file"
                appliedSubtitleSource = "Subtitle file"
                externalCues = cues
                externalCueText = ""
                externalActive = true
                saveSession { it.copy(autoApplySubtitles = false) }
                player.trackSelectionParameters =
                    player.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        .build()
                gestureHint = "Subtitle loaded"
            }
        }
    }

    fun saveScreenshotBitmap(bitmap: android.graphics.Bitmap) {
        // PNG encode + MediaStore write off the main thread so the
        // player/UI never stutters for a screenshot.
        Thread {
            val saved = runCatching {
                val name = "Streamora_${System.currentTimeMillis()}.png"
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(
                            android.provider.MediaStore.Images.Media.RELATIVE_PATH,
                            "Pictures/Streamora",
                        )
                    }
                }
                val uri = context.contentResolver.insert(
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    values,
                ) ?: return@runCatching false
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(
                        android.graphics.Bitmap.CompressFormat.PNG, 100, out,
                    )
                } ?: return@runCatching false
                true
            }.getOrDefault(false)
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                gestureHint = if (saved) "Screenshot saved" else "Screenshot failed"
            }
        }.start()
    }

    fun takeScreenshot() {
        // Capture the VIDEO SURFACE alone, never the window (v1.2.99):
        // the old whole-window PixelCopy ran before the just-hidden
        // controls had redrawn, so it saved the controls plus the
        // letterbox band around the video. The surface is sized to
        // the video's own aspect, so the saved frame is exactly the
        // picture — no controls, no bars, correct aspect.
        val surfaceView = playerViewRef?.videoSurfaceView
        when (surfaceView) {
            is android.view.TextureView -> {
                val bitmap = surfaceView.bitmap
                if (bitmap != null && bitmap.width > 0 && bitmap.height > 0) {
                    saveScreenshotBitmap(bitmap)
                } else {
                    gestureHint = "Screenshot failed"
                }
            }
            is android.view.SurfaceView -> {
                if (surfaceView.width <= 0 || surfaceView.height <= 0 ||
                    !surfaceView.holder.surface.isValid
                ) {
                    gestureHint = "Screenshot failed"
                    return
                }
                val bitmap = android.graphics.Bitmap.createBitmap(
                    surfaceView.width, surfaceView.height,
                    android.graphics.Bitmap.Config.ARGB_8888,
                )
                runCatching {
                    android.view.PixelCopy.request(
                        surfaceView, bitmap,
                        { result ->
                            if (result == android.view.PixelCopy.SUCCESS) {
                                saveScreenshotBitmap(bitmap)
                            } else {
                                gestureHint = "Screenshot failed"
                            }
                        },
                        android.os.Handler(android.os.Looper.getMainLooper()),
                    )
                }.onFailure { gestureHint = "Screenshot failed" }
            }
            else -> gestureHint = "Screenshot failed"
        }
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
                    playerViewRef = this
                }
            },
            update = { view ->
                playerViewRef = view
                // Host reuse across zap/episode: only reattach
                // when the player instance actually changed
                // (rebuild), never per recomposition.
                if (view.player !== player) view.player = player
                view.resizeMode = resizeMode
                runCatching {
                    val fg = when (subtitleColorName) {
                        "Yellow" -> android.graphics.Color.YELLOW
                        "Cyan" -> android.graphics.Color.CYAN
                        "Green" -> android.graphics.Color.GREEN
                        "Pink" -> android.graphics.Color.rgb(255, 122, 198)
                        else -> android.graphics.Color.WHITE
                    }
                    view.subtitleView?.visibility =
                        if (externalActive &&
                            externalCues.isNotEmpty()
                        ) {
                            android.view.View.GONE
                        } else {
                            android.view.View.VISIBLE
                        }
                    view.subtitleView?.setStyle(
                        androidx.media3.ui.CaptionStyleCompat(
                            fg,
                            if (subtitleBackgroundOn) {
                                android.graphics.Color.argb(160, 0, 0, 0)
                            } else android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT,
                            if (subtitleOutlineOn) {
                                androidx.media3.ui.CaptionStyleCompat
                                    .EDGE_TYPE_OUTLINE
                            } else {
                                androidx.media3.ui.CaptionStyleCompat
                                    .EDGE_TYPE_NONE
                            },
                            android.graphics.Color.BLACK,
                            if (subtitleBoldOn) {
                                android.graphics.Typeface.DEFAULT_BOLD
                            } else {
                                android.graphics.Typeface.DEFAULT
                            },
                        )
                    )
                    view.subtitleView?.setFixedTextSize(
                        android.util.TypedValue.COMPLEX_UNIT_SP,
                        subtitleSizeSp.toFloat(),
                    )
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = pinchZoom
                    scaleY = pinchZoom
                    translationX = pinchPanX
                    translationY = pinchPanY
                },
        )

        // Gesture layer
        if (!inPip) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(locked) {
                        detectTapGestures(
                            onTap = {
                                if (!locked) {
                                    showControls = !showControls
                                    if (showControls) {
                                        controlsShownAtMs =
                                            android.os.SystemClock.uptimeMillis()
                                    }
                                }
                            },
                            onDoubleTap = { offset ->
                                if (locked || isLive) return@detectTapGestures
                                // Middle dead-zone: double-tapping the
                                // center (where play/pause lives) only
                                // shows controls, never seeks/pauses.
                                if (offset.x > size.width * 0.35f &&
                                    offset.x < size.width * 0.65f
                                ) {
                                    showControls = true
                                    controlsShownAtMs =
                                        android.os.SystemClock.uptimeMillis()
                                    return@detectTapGestures
                                }
                                val onTv = dlnaDevice != null || castActive
                                if (offset.x < size.width / 2) {
                                    transportSeekBy(-10_000L)
                                    gestureHint =
                                        if (onTv) "-10s on TV" else "-10s"
                                } else {
                                    transportSeekBy(10_000L)
                                    gestureHint =
                                        if (onTv) "+10s on TV" else "+10s"
                                }
                            },
                        )
                    }
                    .pointerInput(locked) {
                        var leftSide = true
                        var accumulated = 0f
                        var activated = false
                        var volumeFloat = 0f
                        var lastHapticStep = -1
                        detectVerticalDragGestures(
                            onDragStart = { offset ->
                                leftSide = offset.x < size.width / 2
                                accumulated = 0f
                                activated = false
                                lastHapticStep = -1
                                val max = audioManager.getStreamMaxVolume(
                                    AudioManager.STREAM_MUSIC
                                ).coerceAtLeast(1)
                                volumeFloat = audioManager.getStreamVolume(
                                    AudioManager.STREAM_MUSIC
                                ).toFloat() / max
                            },
                            onDragEnd = { swipeActive = false },
                            onDragCancel = { swipeActive = false },
                            onVerticalDrag = { change, dragAmount ->
                                if (locked) return@detectVerticalDragGestures
                                accumulated += dragAmount
                                // Dead-zone: taps/small movements and
                                // seek gestures never trigger it.
                                if (!activated &&
                                    kotlin.math.abs(accumulated) < 28f
                                ) {
                                    return@detectVerticalDragGestures
                                }
                                if (!activated) {
                                    activated = true
                                    swipeActive = true
                                    swipeKind = if (leftSide) "brightness"
                                        else "volume"
                                }
                                change.consume()
                                val fraction = -dragAmount /
                                    size.height.toFloat()
                                val nextFraction: Float
                                if (leftSide) {
                                    val window = activity?.window
                                        ?: return@detectVerticalDragGestures
                                    val attrs = window.attributes
                                    val current =
                                        if (attrs.screenBrightness < 0) 0.5f
                                        else attrs.screenBrightness
                                    val next = (current + fraction)
                                        .coerceIn(0.01f, 1f)
                                    attrs.screenBrightness = next
                                    window.attributes = attrs
                                    nextFraction = next
                                } else {
                                    // Continuous accumulator: no
                                    // truncation jumps between steps.
                                    volumeFloat = (volumeFloat + fraction * 1.6f)
                                        .coerceIn(0f, 1f)
                                    val max = audioManager
                                        .getStreamMaxVolume(
                                            AudioManager.STREAM_MUSIC
                                        ).coerceAtLeast(1)
                                    val next = (volumeFloat * max)
                                        .toInt().coerceIn(0, max)
                                    if (next != audioManager.getStreamVolume(
                                            AudioManager.STREAM_MUSIC
                                        )
                                    ) {
                                        audioManager.setStreamVolume(
                                            AudioManager.STREAM_MUSIC, next, 0
                                        )
                                    }
                                    nextFraction = volumeFloat
                                }
                                swipeFraction = nextFraction
                                val step = (nextFraction * 10).toInt()
                                if (step != lastHapticStep) {
                                    lastHapticStep = step
                                    haptics.performHapticFeedback(
                                        androidx.compose.ui.hapticfeedback
                                            .HapticFeedbackType.TextHandleMove
                                    )
                                }
                            },
                        )
                    }
                    // Extra gestures (opt-in, Settings → Playback):
                    // long-press 2x, horizontal swipe-seek, pinch
                    // zoom. Off = today's gestures exactly.
                    .then(
                        if (!settings.extraPlayerGestures) Modifier
                        else Modifier
                            .pointerInput(locked, isLive) {
                                var previousSpeed = 1f
                                var longPressed = false
                                detectTapGestures(
                                    onPress = {
                                        longPressed = false
                                        try {
                                            tryAwaitRelease()
                                        } finally {
                                            if (longPressed) {
                                                player.setPlaybackSpeed(
                                                    MediumLater
                                                        .longPressSpeed(
                                                            false,
                                                            previousSpeed,
                                                        )
                                                )
                                                speed = previousSpeed
                                                gestureHint = null
                                            }
                                        }
                                    },
                                    onLongPress = {
                                        if (!locked && !isLive) {
                                            longPressed = true
                                            previousSpeed = speed
                                            player.setPlaybackSpeed(
                                                MediumLater.longPressSpeed(
                                                    true, previousSpeed,
                                                )
                                            )
                                            gestureHint = "2x"
                                            haptics.performHapticFeedback(
                                                HapticFeedbackType.LongPress
                                            )
                                        }
                                    },
                                )
                            }
                            .pointerInput(locked, isLive) {
                                var totalDrag = 0f
                                detectHorizontalDragGestures(
                                    onDragStart = { totalDrag = 0f },
                                    onDragEnd = {
                                        if (!locked && !isLive) {
                                            val delta =
                                                MediumLater.swipeSeekDeltaMs(
                                                    totalDrag,
                                                    size.width.toFloat(),
                                                )
                                            if (delta != 0L) {
                                                transportSeekBy(delta)
                                                gestureHint =
                                                    (if (delta > 0) "+"
                                                    else "") +
                                                        "${delta / 1000}s"
                                            }
                                        }
                                        totalDrag = 0f
                                    },
                                    onDragCancel = { totalDrag = 0f },
                                    onHorizontalDrag = { change, drag ->
                                        if (!locked && !isLive) {
                                            totalDrag += drag
                                            change.consume()
                                            val delta =
                                                MediumLater.swipeSeekDeltaMs(
                                                    totalDrag,
                                                    size.width.toFloat(),
                                                )
                                            gestureHint =
                                                (if (delta >= 0) "+"
                                                else "") +
                                                    "${delta / 1000}s"
                                        }
                                    },
                                )
                            }
                            .pointerInput(locked) {
                                // Pinch zoom: two pointers only, so
                                // single-finger tap/drag gestures
                                // above are never consumed by it.
                                awaitPointerEventScope {
                                    var lastDistance = 0f
                                    var lastCentroid =
                                        androidx.compose.ui.geometry
                                            .Offset.Zero
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val pressed = event.changes
                                            .filter { it.pressed }
                                        if (locked ||
                                            pressed.size < 2
                                        ) {
                                            lastDistance = 0f
                                            continue
                                        }
                                        val a = pressed[0].position
                                        val b = pressed[1].position
                                        val distance = (a - b)
                                            .getDistance()
                                        val centroid = (a + b) / 2f
                                        if (lastDistance > 0f &&
                                            distance > 0f
                                        ) {
                                            pinchZoom =
                                                MediumLater.pinchZoom(
                                                    pinchZoom,
                                                    distance /
                                                        lastDistance,
                                                )
                                            pinchPanX =
                                                MediumLater.pinchPan(
                                                    pinchPanX,
                                                    centroid.x -
                                                        lastCentroid.x,
                                                    size.width.toFloat(),
                                                    pinchZoom,
                                                )
                                            pinchPanY =
                                                MediumLater.pinchPan(
                                                    pinchPanY,
                                                    centroid.y -
                                                        lastCentroid.y,
                                                    size.height.toFloat(),
                                                    pinchZoom,
                                                )
                                            if (pinchZoom <= 1f) {
                                                pinchPanX = 0f
                                                pinchPanY = 0f
                                            }
                                            pressed.forEach {
                                                it.consume()
                                            }
                                        }
                                        lastDistance = distance
                                        lastCentroid = centroid
                                    }
                                }
                            }
                    )
            )
        }

        // Searched/local subtitle overlay (no stream reload).
        // Same size/colour/background choices as embedded
        // subtitles; sits above the gesture layer, below
        // controls, and never intercepts touches.
        if (externalActive && externalCueText.isNotBlank() && !inPip) {
            val cueColor = subtitleComposeColor(subtitleColorName)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(
                        start = 24.dp, end = 24.dp,
                        bottom = if (showControls) 118.dp else 40.dp,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    externalCueText,
                    color = cueColor,
                    fontSize = subtitleSizeSp.sp,
                    fontWeight = if (subtitleBoldOn) {
                        FontWeight.Bold
                    } else {
                        FontWeight.Normal
                    },
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        shadow = if (subtitleOutlineOn) {
                            androidx.compose.ui.graphics.Shadow(
                                color = Color.Black,
                                offset = androidx.compose.ui.geometry
                                    .Offset(1.5f, 1.5f),
                                blurRadius = 3f,
                            )
                        } else {
                            null
                        },
                    ),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (subtitleBackgroundOn) {
                                Color.Black.copy(alpha = 0.63f)
                            } else {
                                Color.Transparent
                            }
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }

        if (isBuffering && errorText == null && !inPip) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(84.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
                    .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(72.dp),
                    color = NovaColors.Magenta,
                    trackColor = Color.White.copy(alpha = 0.15f),
                    strokeWidth = 4.dp,
                )
                NovaLogo(size = 34.dp)
            }
        }

        // Premium swipe indicator: vertical glass pill on the swiped
        // side, spring-smoothed fill, icon + percent, clean fade.
        if (swipeKind != null && !inPip) {
            val targetAlpha = if (swipeActive) 1f else 0f
            val alpha by animateFloatAsState(
                targetAlpha, tween(if (swipeActive) 120 else 450),
                label = "swipeAlpha",
            )
            val fill by animateFloatAsState(
                swipeFraction,
                androidx.compose.animation.core.spring(
                    dampingRatio = 0.85f, stiffness = 420f,
                ),
                label = "swipeFill",
            )
            LaunchedEffect(swipeActive, swipeKind) {
                if (!swipeActive) {
                    delay(500)
                    swipeKind = null
                }
            }
            if (alpha > 0.01f) {
                Column(
                    modifier = Modifier
                        .align(
                            if (swipeKind == "brightness")
                                Alignment.CenterStart
                            else Alignment.CenterEnd
                        )
                        .padding(horizontal = 22.dp)
                        .graphicsLayer { this.alpha = alpha }
                        .width(52.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .border(
                            1.dp, Color.White.copy(alpha = 0.2f),
                            RoundedCornerShape(26.dp),
                        )
                        .padding(vertical = 14.dp),
                    horizontalAlignment =
                        androidx.compose.ui.Alignment.CenterHorizontally,
                ) {
                    Icon(
                        if (swipeKind == "brightness")
                            Icons.Filled.BrightnessHigh
                        else Icons.Filled.VolumeUp,
                        contentDescription = null, tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .width(6.dp)
                            .height(130.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color.White.copy(alpha = 0.22f)),
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(6.dp)
                                .height((130f * fill.coerceIn(0f, 1f)).dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(NovaColors.accentGradientVertical),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "${(swipeFraction * 100).toInt()}%",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }

        gestureHint?.let { hint ->
            // Seek badge lives on its own side (approved):
            // -10 left, +10 right, premium gradient rim, no
            // ripple and never over the center buffering ring.
            val seekBack = hint.startsWith("-10s")
            val seekForward = hint.startsWith("+10s")
            Surface(
                modifier = Modifier
                    .align(
                        when {
                            seekBack -> Alignment.CenterStart
                            seekForward -> Alignment.CenterEnd
                            else -> Alignment.Center
                        }
                    )
                    .padding(
                        start = if (seekBack) 28.dp else 0.dp,
                        end = if (seekForward) 28.dp else 0.dp,
                    ),
                shape = RoundedCornerShape(50),
                color = Color.Black.copy(alpha = 0.72f),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    if (seekBack || seekForward)
                        NovaColors.accentGradient
                    else androidx.compose.ui.graphics.SolidColor(
                        Color.White.copy(alpha = 0.2f)
                    ),
                ),
                shadowElevation = if (seekBack || seekForward) 12.dp else 0.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (seekBack || seekForward) {
                        Icon(
                            if (seekBack) Icons.Filled.Replay10
                            else Icons.Filled.Forward10,
                            null, tint = Color.White,
                        )
                        Spacer(Modifier.width(8.dp))
                    } else if (hint.startsWith("Brightness")) {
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

        // Stylish aspect-ratio toast: gradient-rimmed glass pill
        // naming the mode the tap just changed to (Fit/Fill/Zoom).
        AnimatedVisibility(
            visible = aspectToast != null && !inPip,
            enter = fadeIn(tween(180)) + scaleIn(
                tween(260, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)),
                initialScale = 0.88f,
            ),
            exit = fadeOut(tween(160)) + scaleOut(
                tween(160), targetScale = 0.94f,
            ),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 92.dp),
        ) {
            val toast = aspectToast
            if (toast != null) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .border(
                            1.dp, NovaColors.accentGradient,
                            RoundedCornerShape(50),
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(NovaColors.accentGradient),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.AspectRatio,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            "Aspect ratio · ${toast.first}",
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            toast.second,
                            color = Color.White.copy(alpha = 0.78f),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }

        if (statsOn && !inPip) {
            val vf = player.videoFormat
            val af = player.audioFormat
            val snapshot = PlaybackStats.Snapshot(
                stateLabel = when {
                    errorText != null -> "Error"
                    localStoppedForHandoff -> "Stopped"
                    isBuffering -> "Buffering"
                    isPlaying -> "Playing"
                    else -> "Paused"
                },
                formatLabel = PlaybackStats.formatLabel(
                    activePlaybackUrl, request.ext,
                ),
                serverLabel = PlaybackStats.serverLabel(
                    activePlaybackUrl, request.url,
                ),
                videoWidth = vf?.width ?: 0,
                videoHeight = vf?.height ?: 0,
                frameRate = vf?.frameRate ?: 0f,
                videoBitrateKbps = (vf?.bitrate ?: 0) / 1000,
                videoCodec = PlaybackRecovery.friendlyCodec(
                    vf?.codecs ?: vf?.sampleMimeType
                ),
                audioCodec = PlaybackRecovery.friendlyCodec(
                    af?.codecs ?: af?.sampleMimeType
                ),
                audioSampleRate = af?.sampleRate ?: 0,
                audioChannels = af?.channelCount ?: 0,
                audioBitrateKbps = (af?.bitrate ?: 0) / 1000,
                bufferedAheadMs = (bufferedMs - positionMs)
                    .coerceAtLeast(0L),
                bufferedPercent = player.bufferedPercentage,
                bandwidthKbps = bandwidthKbps,
                droppedFrames = droppedFramesTotal,
                speed = speed,
                channelNumber = request.channelNumber,
                recoveryAttempts = recoveryAttempt,
            )
            Surface(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 64.dp, start = 12.dp),
                shape = RoundedCornerShape(16.dp),
                color = Color.Black.copy(alpha = 0.62f),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp, Color.White.copy(alpha = 0.18f),
                ),
            ) {
                Text(
                    PlaybackStats.overlayLines(snapshot)
                        .joinToString("\n"),
                    color = Color.White,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }

        // Skip Intro / Next Episode (timestamp databases): shown even
        // when controls are hidden, only inside the actual segment.
        // Re-validated against the real duration; no data = no button.
        val activeSegments = if (settings.skipSegmentsEnabled && !inPip && !locked) {
            skipSegments?.let { SkipSegments.validate(it, durationMs) }
        } else null
        val introSeg = activeSegments?.intro
        val creditsSeg = activeSegments?.credits
        val hasNextEpisode = request.episodeIndex in 0 until request.episodes.lastIndex
        val segmentLandscape =
            LocalConfiguration.current.screenWidthDp >
                LocalConfiguration.current.screenHeightDp
        when {
            introSeg?.endMs != null &&
                positionMs >= introSeg.startMs && positionMs < introSeg.endMs -> {
                TextButton(
                    onClick = {
                        exactPhoneSeekTo(introSeg.endMs, toleranceMs = 0L)
                        positionMs = introSeg.endMs
                        gestureHint = "Intro skipped"
                    },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(
                            end = 16.dp,
                            bottom = CatalogQuery
                                .playerSkipIntroBottomDp(segmentLandscape).dp,
                        )
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .border(
                            1.dp, Color.White.copy(alpha = 0.45f),
                            RoundedCornerShape(50),
                        ),
                ) {
                    Text(
                        "Skip Intro",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            creditsSeg != null && hasNextEpisode &&
                positionMs >= creditsSeg.startMs && !playbackEnded -> {
                TextButton(
                    onClick = { navEpisode(1) },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(
                            end = 16.dp,
                            bottom = CatalogQuery
                                .playerSkipIntroBottomDp(segmentLandscape).dp,
                        )
                        .clip(RoundedCornerShape(50))
                        .background(NovaColors.accentGradientDiagonal)
                        .border(
                            1.dp, Color.White.copy(alpha = 0.45f),
                            RoundedCornerShape(50),
                        ),
                ) {
                    Text(
                        "Next Episode",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        if (autoNextCountdown >= 0 && !inPip) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 96.dp),
                shape = RoundedCornerShape(20.dp),
                color = Color.Black.copy(alpha = 0.78f),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp, Color.White.copy(alpha = 0.2f),
                ),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        stringResource(R.string.player_next_episode_in, autoNextCountdown),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                    Row {
                        TextButton(onClick = { autoNextCountdown = -1 }) {
                            Text("Cancel")
                        }
                        TextButton(onClick = {
                            autoNextCountdown = -1
                            navEpisode(1)
                        }) { Text("Play now") }
                    }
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
                        // Manual retry earns a fresh bounded
                        // recovery budget on the current URL.
                        recoveryAttempt = 0
                        loadPlaybackUrl(
                            activePlaybackUrl, recoveryResumeMs(),
                        )
                    }) { Text("Retry") }
                    TextButton(onClick = exitPlayer) { Text("Back") }
                }
            }
        }

        if (locked && !inPip) {
            GlassIconButton(
                icon = Icons.Filled.Lock,
                contentDescription = "Unlock controls",
                onClick = { locked = false; showControls = true },
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .windowInsetsPadding(WindowInsets.displayCutout)
                    .padding(12.dp),
                size = 52.dp,
                iconSize = 24.dp,
            )
        }

        val nowSec = System.currentTimeMillis() / 1000
        val nowProgram = epgPrograms.firstOrNull { it.start <= nowSec && nowSec < it.end }
        val nextProgram = epgPrograms.firstOrNull { it.start > nowSec }

        // Premium one-shot controls choreography (Mohammed:
        // really cool fade in/out, NO constant animation). The
        // old whole-overlay scale+slide moved every control as
        // one block and the center row ALSO replayed the card
        // bouncyEntrance, so it felt busy and distorted. Now
        // each zone settles in with a short stagger — top drops
        // in, center fades with a soft scale, side controls
        // glide from the edge, bottom rises — then everything
        // is perfectly still. Exit is faster and reverses, so
        // hiding feels instant. Transform/alpha only: no layout
        // size animation, no neighbour movement, Animation v2
        // elsewhere untouched. Reduce-motion/data-saver (bouncy
        // off) gets a calm fade only.
        // Rotation settling (v1.2.156): for ~0.5s after the
        // orientation flips, controls use a calm fade only. The
        // staggered slide/scale transforms were being clipped
        // mid-rotation (center row cut in half for a second)
        // while window bounds/insets caught up with the new
        // orientation. Normal show/hide keeps the premium
        // choreography exactly as before.
        val configLandscape = LocalConfiguration.current
            .let { it.screenWidthDp > it.screenHeightDp }
        var lastConfigLandscape by remember {
            mutableStateOf(configLandscape)
        }
        var rotationSettling by remember { mutableStateOf(false) }
        LaunchedEffect(configLandscape) {
            if (configLandscape != lastConfigLandscape) {
                lastConfigLandscape = configLandscape
                rotationSettling = true
                delay(500)
                rotationSettling = false
            }
        }
        // Controls animate with graphicsLayer alpha/translation
        // ONLY -- no AnimatedVisibility, no slide transition.
        // Same premium stagger: top drops, center fades, side
        // glides, bottom rises, then perfectly still; exit
        // faster. Rotation or reduce-motion: calm fade only.
        // NOTE (v1.2.160): removing AnimatedVisibility was NOT
        // the half-cut center row fix -- the real clip was
        // Modifier.offset after the center row's alpha layer;
        // see playerCenterControls. Do not reintroduce an
        // offset outside/after any zone's alpha layer.
        val controlsTarget = showControls && !locked && !inPip
        val controlsProgress by animateFloatAsState(
            targetValue = if (controlsTarget) 1f else 0f,
            animationSpec = tween(
                if (controlsTarget) 340 else 170,
                easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f),
            ),
            label = "controlsProgress",
        )
        val controlsPremium = AnimationPrefs.bouncy &&
            !rotationSettling
        fun zone(delay: Float): Float =
            ((controlsProgress - delay) / (1f - delay))
                .coerceIn(0f, 1f)
        val topZone = zone(0f)
        val centerZone = zone(0.13f)
        val sideZone = zone(0.16f)
        val bottomZone = zone(0.2f)
        if (controlsTarget || controlsProgress > 0.01f) {
          BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val landscape = maxWidth > maxHeight
            // Top bar: cinematic scrim + glass controls
            Column(
                modifier = Modifier
                    .graphicsLayer {
                        alpha = topZone
                        translationY = if (controlsPremium) {
                            -(1f - topZone) * 28f
                        } else {
                            0f
                        }
                    }
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Black.copy(alpha = 0.78f),
                                Color.Black.copy(alpha = 0.35f),
                                Color.Transparent,
                            )
                        )
                    )
                    // Clear of punch-hole camera / cutout + status bar in
                    // portrait and landscape (immersive hides the bars,
                    // but the cutout inset remains).
                    .windowInsetsPadding(
                        WindowInsets.displayCutout.union(WindowInsets.statusBars)
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlassIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        onClick = exitPlayer,
                        size = 46.dp,
                        iconSize = 22.dp,
                    )
                    if (request.icon.isNotBlank() || isLive) {
                        Spacer(Modifier.width(10.dp))
                        PosterImage(
                            url = request.icon,
                            type = request.type,
                            title = request.title,
                            fitLogo = isLive,
                            modifier = Modifier
                                .size(width = 52.dp, height = 38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(
                                    1.dp, Color.White.copy(alpha = 0.22f),
                                    RoundedCornerShape(10.dp),
                                ),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            request.title,
                            color = Color.White,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val subtitle = when {
                            nowProgram != null -> buildString {
                                append("Now: ${nowProgram.title}")
                                nextProgram?.let { append("  ·  Next: ${it.title}") }
                            }
                            request.channelNumber > 0 -> "Channel ${request.channelNumber}"
                            request.isCatchup -> "Catch-up"
                            else -> ""
                        }
                        if (subtitle.isNotBlank()) {
                            Text(
                                subtitle,
                                color = Color.White.copy(alpha = 0.82f),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (isLive) {
                        LiveBadge()
                        Spacer(Modifier.width(8.dp))
                    }
                    CastButton()
                    Spacer(Modifier.width(8.dp))
                    GlassIconButton(
                        icon = Icons.Filled.Groups,
                        contentDescription = "Watch Together",
                        onClick = { showWatchTogether = true },
                        size = 46.dp,
                        iconSize = 22.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    GlassIconButton(
                        icon = Icons.Filled.PictureInPictureAlt,
                        contentDescription = "Picture in picture",
                        onClick = {
                            // Manual PiP: always available while player is open.
                            if (CatalogQuery.shouldManualPip(PlayerHolder.playerActive)) {
                                val builder = PictureInPictureParams.Builder()
                                    .setAspectRatio(pipAspectRatio(player))
                                    .setActions(
                                        pipRemoteActions(
                                            context, isPlaying, isLive,
                                        )
                                    )
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    builder.setAutoEnterEnabled(false)
                                }
                                runCatching {
                                    activity?.enterPictureInPictureMode(builder.build())
                                }
                            }
                        },
                        size = 46.dp,
                        iconSize = 22.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    GlassIconButton(
                        icon = Icons.Filled.LockOpen,
                        contentDescription = "Lock controls",
                        onClick = { locked = true; showControls = false },
                        size = 46.dp,
                        iconSize = 22.dp,
                    )
                }
            }

            // Center controls. Landscape shift + fade go
            // through playerCenterControls: NEVER put
            // Modifier.offset after an alpha graphicsLayer
            // here -- that clipped the top half of this row
            // during every fade (see that function).
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .playerCenterControls(landscape, centerZone),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (request.episodes.isNotEmpty()) {
                    GlassIconButton(
                        icon = Icons.Filled.SkipPrevious,
                        contentDescription = "Previous episode",
                        onClick = { navEpisode(-1) },
                        size = if (landscape) 42.dp else 48.dp,
                        iconSize = 28.dp,
                    )
                }
                if (!isLive) {
                    GlassIconButton(
                        icon = Icons.Filled.Replay10,
                        contentDescription = "Back 10 seconds",
                        onClick = {
                            if (transportClickAllowed()) {
                                transportSeekBy(-10_000L)
                            }
                        },
                        size = if (landscape) 46.dp else 54.dp,
                        iconSize = 32.dp,
                    )
                }
                val playInteraction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .size(CatalogQuery.playerPlayButtonDp(landscape).dp)
                        .pressBounce(playInteraction, 0.9f)
                        .shadow(
                            22.dp, CircleShape, clip = false,
                            ambientColor = NovaColors.Magenta,
                            spotColor = NovaColors.Magenta,
                        )
                        .clip(CircleShape)
                        .background(NovaColors.accentGradientDiagonal)
                        .border(2.dp, NovaColors.accentGradient, CircleShape)
                        .border(1.dp, Color.White.copy(alpha = 0.45f), CircleShape)
                        .clickable(interactionSource = playInteraction, indication = null) {
                            if (!transportClickAllowed()) {
                                // Tap that showed/hid controls landing
                                // on the fading center button: ignore.
                            } else if (castGateHeld() &&
                                dlnaDevice == null && !castActive
                            ) {
                                gestureHint = "Sending to TV…"
                            } else if (dlnaDevice != null) {
                                toggleDlnaPlayPause()
                            } else if (castActive) {
                                toggleCastPlayPause()
                            } else if (localStoppedForHandoff) {
                                loadPlaybackUrl(
                                    activePlaybackUrl, handoffResumeMs,
                                )
                            } else if (player.isPlaying) {
                                player.pause()
                            } else {
                                // Buffering tap = play intent;
                                // playWhenReady here paused a
                                // buffering title (v1.2.197).
                                player.play()
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    val playPop = animateFloatAsState(
                        targetValue = if (isPlaying) 1f else 1.28f,
                        animationSpec = AnimationPrefs.popSpec(),
                        label = "playIconPop",
                    )
                    Icon(
                        if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = Color.White,
                        modifier = Modifier
                            .size(if (landscape) 40.dp else 48.dp)
                            .graphicsLayer {
                                scaleX = playPop.value
                                scaleY = playPop.value
                                rotationZ = (playPop.value - 1f) *
                                    (1.28f - playPop.value) * 220f
                            },
                    )
                }
                if (!isLive) {
                    GlassIconButton(
                        icon = Icons.Filled.Forward10,
                        contentDescription = "Forward 10 seconds",
                        onClick = {
                            if (transportClickAllowed()) {
                                transportSeekBy(10_000L)
                            }
                        },
                        size = if (landscape) 46.dp else 54.dp,
                        iconSize = 32.dp,
                    )
                }
                if (request.episodes.isNotEmpty()) {
                    GlassIconButton(
                        icon = Icons.Filled.SkipNext,
                        contentDescription = "Next episode",
                        onClick = { navEpisode(1) },
                        size = if (landscape) 42.dp else 48.dp,
                        iconSize = 28.dp,
                    )
                }
            }

            // Channel zap (live) + channel drawer (Batch B)
            if (request.liveSiblings.size > 1 ||
                liveChannels.size > 1
            ) {
                Column(
                    modifier = Modifier
                        .graphicsLayer {
                            alpha = sideZone
                            translationX = if (controlsPremium) {
                                (1f - sideZone) * 36f
                            } else {
                                0f
                            }
                        }
                        .align(Alignment.CenterEnd)
                        .padding(end = 8.dp),
                ) {
                    GlassIconButton(
                        icon = Icons.Filled.KeyboardArrowUp,
                        contentDescription = "Next channel",
                        onClick = { navZap(1) },
                        size = 48.dp,
                        iconSize = 26.dp,
                    )
                    if (liveChannels.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        GlassIconButton(
                            icon = Icons.Filled.List,
                            contentDescription = "Channel list",
                            onClick = { showChannelDrawer = true },
                            size = 48.dp,
                            iconSize = 26.dp,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    GlassIconButton(
                        icon = Icons.Filled.KeyboardArrowDown,
                        contentDescription = "Previous channel",
                        onClick = { navZap(-1) },
                        size = 48.dp,
                        iconSize = 26.dp,
                    )
                }
            }

            // Legacy fixed-seconds skip, only when timestamp segments are
            // off (with them on, no data for an episode means no button).
            if (!settings.skipSegmentsEnabled && !isLive &&
                positionMs < 180_000 && durationMs > 0
            ) {
                TextButton(
                    onClick = {
                        transportSeekBy(
                            settings.skipIntroSeconds * 1000L,
                        )
                        gestureHint = "Skipped ${settings.skipIntroSeconds}s"
                    },
                    modifier = Modifier
                        .graphicsLayer {
                            alpha = sideZone
                            translationX = if (controlsPremium) {
                                (1f - sideZone) * 36f
                            } else {
                                0f
                            }
                        }
                        .align(Alignment.BottomEnd)
                        .padding(
                            end = 16.dp,
                            bottom = CatalogQuery.playerSkipIntroBottomDp(landscape).dp,
                        )
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .border(
                            1.dp, Color.White.copy(alpha = 0.25f),
                            RoundedCornerShape(50),
                        ),
                ) {
                    Text(
                        "Skip intro +${settings.skipIntroSeconds}s",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            // Bottom glass control bar with hero seek bar
            Column(
                modifier = Modifier
                    .graphicsLayer {
                        alpha = bottomZone
                        translationY = if (controlsPremium) {
                            (1f - bottomZone) * 28f
                        } else {
                            0f
                        }
                    }
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.45f),
                                Color.Black.copy(alpha = 0.82f),
                            )
                        )
                    )
                    .padding(horizontal = 14.dp, vertical = if (landscape) 6.dp else 12.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(28.dp))
                        .background(Color.Black.copy(alpha = 0.48f))
                        .border(
                            1.dp, Color.White.copy(alpha = 0.16f),
                            RoundedCornerShape(28.dp),
                        )
                        .padding(horizontal = 16.dp, vertical = if (landscape) 4.dp else 10.dp),
                ) {
                    if (isLive) {
                        LiveEdgeBar(nowProgram = nowProgram, nowSec = nowSec)
                    } else if (durationMs > 0) {
                        if (request.isCatchup) {
                            Text(
                                "Catch-up · behind live",
                                color = NovaColors.LiveRed,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }
                        NovaSeekBar(
                            compact = landscape,
                            positionMs = positionMs,
                            durationMs = durationMs,
                            bufferedMs = bufferedMs,
                            scrubbing = scrubbing,
                            scrubValue = scrubValue,
                            onScrubStart = { fraction ->
                                scrubbing = true
                                scrubValue = fraction
                            },
                            onScrub = { fraction -> scrubValue = fraction },
                            onScrubEnd = {
                                val target =
                                    (scrubValue * durationMs).toLong()
                                transportSeekTo(target)
                                scrubbing = false
                            },
                            onTapSeek = { fraction ->
                                val target =
                                    (fraction * durationMs).toLong()
                                transportSeekTo(target)
                            },
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = { showSpeedDialog = true }) {
                            Icon(Icons.Filled.Speed, contentDescription = "Playback speed", tint = Color.White)
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "${speed}x",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    // Tap cycles Fit -> Fill -> Zoom
                                    // (no list); stylish toast below
                                    // says what it changed to.
                                    val next = CatalogQuery
                                        .nextAspectMode(resizeMode)
                                    resizeMode = next
                                    pinchZoom = 1f
                                    pinchPanX = 0f
                                    pinchPanY = 0f
                                    saveSession {
                                        it.copy(resizeMode = next)
                                    }
                                    aspectToast = CatalogQuery
                                        .aspectModeLabel(next)
                                },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    Icons.Filled.AspectRatio,
                                    "Aspect ratio: " +
                                        CatalogQuery
                                            .aspectModeLabel(resizeMode)
                                            .first +
                                        ". Tap to change",
                                    tint = Color.White,
                                )
                            }
                            IconButton(onClick = { showAudioDialog = true }, modifier = Modifier.size(48.dp)) {
                                Icon(
                                    Icons.Filled.Audiotrack, "Audio tracks",
                                    tint = Color.White,
                                )
                            }
                            IconButton(onClick = { showSubtitleDialog = true }, modifier = Modifier.size(48.dp)) {
                                Icon(
                                    Icons.Filled.Subtitles, "Subtitles",
                                    tint = Color.White,
                                )
                            }
                            IconButton(onClick = { showMoreDialog = true }, modifier = Modifier.size(48.dp)) {
                                Icon(
                                    Icons.Filled.MoreVert, stringResource(R.string.player_more_options),
                                    tint = Color.White,
                                )
                            }
                        }
                    }
                }
            }
          }
        }
    }

    if (showSpeedDialog) {
        PlayerSheet(
            onDismissRequest = { showSpeedDialog = false },
            title = { Text(stringResource(R.string.player_playback_speed)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(
                        listOf(0.5f, 0.75f, 1f),
                        listOf(1.25f, 1.5f, 2f),
                    ).forEach { row ->
                        Row(
                            horizontalArrangement =
                                Arrangement.spacedBy(8.dp),
                        ) {
                            row.forEach { s ->
                                NovaChip(
                                    label = if (s == 1f) {
                                        "Normal"
                                    } else {
                                        "${s}x"
                                    },
                                    selected = s == speed,
                                    modifier = Modifier.weight(1f),
                                    fillWidth = true,
                                ) {
                                    speed = s
                                    saveSession { it.copy(speed = s) }
                                    player.setPlaybackSpeed(s)
                                    showSpeedDialog = false
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSpeedDialog = false }) { Text(stringResource(R.string.action_close)) }
            },
        )
    }

    if (showAudioDialog || showSubtitleDialog) {
        val trackType = if (showAudioDialog) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT
        val groups = tracks?.groups?.filter { it.type == trackType } ?: emptyList()
        PlayerSheet(
            onDismissRequest = { showAudioDialog = false; showSubtitleDialog = false },
            title = { Text(stringResource(if (showAudioDialog) R.string.player_audio_track else R.string.player_subtitles)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!showAudioDialog) {
                        SheetOption(
                            label = stringResource(
                                R.string.player_subtitles_off,
                            ),
                            icon = Icons.Filled.ClosedCaption,
                            selected = session.subtitlesOff &&
                                !externalActive,
                        ) {
                            player.trackSelectionParameters = player.trackSelectionParameters
                                .buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                .build()
                            // Keep the downloaded subtitle in
                            // the selector for instant re-use.
                            externalActive = false
                            externalCueText = ""
                            saveSession {
                                it.copy(
                                    subtitlesOff = true,
                                    autoApplySubtitles = false,
                                )
                            }
                            showSubtitleDialog = false
                        }
                    }
                    if (!showAudioDialog &&
                        appliedSubtitleUri.isNotBlank()
                    ) {
                        // The chosen searched/local subtitle stays
                        // in the selector, marked selected — it is
                        // overlay cues, not a stream track, so it
                        // used to disappear from here once picked.
                        SheetOption(
                            label = appliedSubtitleLabel.ifBlank {
                                "Downloaded subtitle"
                            },
                            subtitle = listOf(
                                appliedSubtitleSource,
                                if (externalActive) {
                                    "Selected · now showing"
                                } else {
                                    "Tap to show again"
                                },
                            ).filter { it.isNotBlank() }
                                .joinToString(" · "),
                            icon = Icons.Filled.ClosedCaption,
                            selected = externalActive,
                        ) {
                            if (!externalActive) {
                                externalActive = true
                                player.trackSelectionParameters =
                                    player.trackSelectionParameters
                                        .buildUpon()
                                        .setTrackTypeDisabled(
                                            C.TRACK_TYPE_TEXT, true,
                                        )
                                        .build()
                                saveSession {
                                    it.copy(
                                        subtitlesOff = false,
                                        autoApplySubtitles =
                                            appliedSubtitleSource ==
                                                "Online subtitle",
                                    )
                                }
                            }
                            // Keep the sheet open so the look
                            // controls below can be adjusted
                            // against the live preview.
                        }
                    }
                    if (groups.isEmpty() &&
                        (showAudioDialog ||
                            appliedSubtitleUri.isBlank())
                    ) {
                        Text(
                            "No ${if (showAudioDialog) "audio" else "subtitle"} tracks in this stream.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = NovaColors.TextSecondary,
                        )
                    }
                    groups.forEach { group ->
                        for (i in 0 until group.length) {
                            val format = group.getTrackFormat(i)
                            val supported = group.isTrackSupported(i)
                            val languageDisplay = format.language
                                ?.takeIf {
                                    it.isNotBlank() &&
                                        !it.equals("und", true)
                                }
                                ?.let { code ->
                                    java.util.Locale
                                        .forLanguageTag(code)
                                        .getDisplayLanguage(
                                            java.util.Locale.ENGLISH
                                        )
                                        .replaceFirstChar {
                                            it.uppercase()
                                        }
                                }
                                .orEmpty()
                            val label = PlaybackRecovery.trackLabel(
                                label = format.label,
                                languageDisplay = languageDisplay,
                                languageCode = format.language,
                                codecs = format.codecs
                                    ?: format.sampleMimeType,
                                channelCount = if (showAudioDialog) {
                                    format.channelCount
                                } else {
                                    0
                                },
                                bitrate = format.bitrate,
                                index = i,
                            )
                            SheetOption(
                                label = label,
                                subtitle = if (!supported) {
                                    "Unsupported on this device"
                                } else if (
                                    format.selectionFlags and
                                    C.SELECTION_FLAG_FORCED != 0
                                ) {
                                    "Forced"
                                } else {
                                    ""
                                },
                                selected = group.isTrackSelected(i) &&
                                    (showAudioDialog || !externalActive),
                                // Unsupported tracks render grey
                                // and cannot be selected — picking
                                // one used to silence the title.
                                enabled = supported,
                                icon = if (showAudioDialog) {
                                    Icons.Filled.Audiotrack
                                } else {
                                    Icons.Filled.ClosedCaption
                                },
                            ) {
                                player.trackSelectionParameters = player.trackSelectionParameters
                                    .buildUpon()
                                    .setTrackTypeDisabled(trackType, false)
                                    .setOverrideForType(
                                        TrackSelectionOverride(group.mediaTrackGroup, i)
                                    )
                                    .build()
                                // Remember by language for the next
                                // episode (index order may differ).
                                val chosenLanguage = format.language.orEmpty()
                                if (!showAudioDialog) {
                                    // Embedded choice replaces any
                                    // online auto-apply intent; the
                                    // downloaded subtitle stays in
                                    // the selector for instant reuse.
                                    externalActive = false
                                    externalCueText = ""
                                }
                                saveSession {
                                    if (showAudioDialog) {
                                        if (chosenLanguage.isNotBlank()) {
                                            it.copy(
                                                audioTrackLanguage = chosenLanguage,
                                            )
                                        } else {
                                            it
                                        }
                                    } else {
                                        it.copy(
                                            subtitleTrackLanguage =
                                                chosenLanguage.ifBlank {
                                                    it.subtitleTrackLanguage
                                                },
                                            subtitlesOff = false,
                                            autoApplySubtitles = false,
                                        )
                                    }
                                }
                                showAudioDialog = false
                                showSubtitleDialog = false
                            }
                        }
                    }
                    if (!showAudioDialog) {
                        // Subtitle look editor with LIVE preview
                        // (v1.2.156): every change re-renders the
                        // preview stage instantly and applies to
                        // the real subtitle (overlay + embedded)
                        // at the same time. Persisted per viewer.
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Subtitle look",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        SubtitleStylePreview(
                            sizeSp = subtitleSizeSp,
                            colorName = subtitleColorName,
                            background = subtitleBackgroundOn,
                            bold = subtitleBoldOn,
                            outline = subtitleOutlineOn,
                            previewText = externalCueText,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement =
                                Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                "Size ${subtitleSizeSp}sp",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            NovaSlider(
                                value = subtitleSizeSp.toFloat(),
                                onValueChange = { v ->
                                    subtitleSizeSp = v.toInt()
                                        .coerceIn(12, 32)
                                },
                                onValueChangeFinished = {
                                    saveSession {
                                        it.copy(
                                            subtitleSizeSp =
                                                subtitleSizeSp,
                                        )
                                    }
                                    persistSubtitleStyle()
                                },
                                valueRange = 12f..32f,
                                steps = 19,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            AppSettings.SUBTITLE_COLORS.forEach { color ->
                                NovaChip(
                                    label = color,
                                    selected = subtitleColorName == color,
                                    modifier = Modifier.weight(1f),
                                    fillWidth = true,
                                ) {
                                    subtitleColorName = color
                                    persistSubtitleStyle()
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            NovaChip(
                                label = "Background",
                                selected = subtitleBackgroundOn,
                                modifier = Modifier.weight(1f),
                                fillWidth = true,
                            ) {
                                subtitleBackgroundOn =
                                    !subtitleBackgroundOn
                                persistSubtitleStyle()
                            }
                            NovaChip(
                                label = "Bold",
                                selected = subtitleBoldOn,
                                modifier = Modifier.weight(1f),
                                fillWidth = true,
                            ) {
                                subtitleBoldOn = !subtitleBoldOn
                                persistSubtitleStyle()
                            }
                            NovaChip(
                                label = "Outline",
                                selected = subtitleOutlineOn,
                                modifier = Modifier.weight(1f),
                                fillWidth = true,
                            ) {
                                subtitleOutlineOn = !subtitleOutlineOn
                                persistSubtitleStyle()
                            }
                        }
                        Text(
                            "Delay: " +
                                PlaybackRecovery.subtitleDelayLabel(
                                    subtitleDelayMs
                                ) +
                                if (subtitleDelayMs > 0) {
                                    " (later)"
                                } else if (subtitleDelayMs < 0) {
                                    " (earlier)"
                                } else {
                                    ""
                                },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NovaChip(
                                label = "Delay -", selected = false,
                                modifier = Modifier.weight(1f),
                                fillWidth = true,
                            ) {
                                setSubtitleDelay(subtitleDelayMs - 250L)
                            }
                            NovaChip(
                                label = "Delay +", selected = false,
                                modifier = Modifier.weight(1f),
                                fillWidth = true,
                            ) {
                                setSubtitleDelay(subtitleDelayMs + 250L)
                            }
                            if (subtitleDelayMs != 0L) {
                                NovaChip(
                                    label = "Reset", selected = false,
                                    modifier = Modifier.weight(1f),
                                    fillWidth = true,
                                ) { setSubtitleDelay(0L) }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showAudioDialog = false; showSubtitleDialog = false
                }) { Text(stringResource(R.string.action_close)) }
            },
        )
    }

    if (showInfoDialog) {
        val vf = player.videoFormat
        val af = player.audioFormat
        PlayerSheet(
            onDismissRequest = { showInfoDialog = false },
            title = { Text("Stream info") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SheetInfoRow("Title", request.title)
                    SheetInfoRow(
                        "State",
                        when {
                            errorText != null -> "Error"
                            localStoppedForHandoff -> "Stopped"
                            isBuffering -> "Buffering"
                            isPlaying -> "Playing"
                            else -> "Paused"
                        },
                    )
                    SheetInfoRow(
                        "Format",
                        PlaybackStats.formatLabel(
                            activePlaybackUrl, request.ext,
                        ) + " · " + PlaybackStats.serverLabel(
                            activePlaybackUrl, request.url,
                        ),
                    )
                    if (vf != null) {
                        SheetInfoRow(
                            "Video",
                            "${vf.width}×${vf.height}" +
                                (if (vf.frameRate > 0) {
                                    " @ ${vf.frameRate} fps"
                                } else {
                                    ""
                                }),
                        )
                        PlaybackRecovery.friendlyCodec(
                            vf.codecs ?: vf.sampleMimeType
                        ).takeIf { it.isNotBlank() }?.let {
                            SheetInfoRow("Video codec", it)
                        }
                        if (vf.bitrate > 0) {
                            SheetInfoRow(
                                "Video bitrate",
                                PlaybackStats.formatKbps(vf.bitrate / 1000),
                            )
                        }
                    } else {
                        SheetInfoRow("Video", "Not available yet")
                    }
                    if (af != null) {
                        SheetInfoRow(
                            "Audio",
                            listOf(
                                PlaybackRecovery.friendlyCodec(
                                    af.codecs ?: af.sampleMimeType
                                ),
                                PlaybackRecovery.channelLayout(
                                    af.channelCount
                                ),
                                if (af.sampleRate > 0) {
                                    "${af.sampleRate} Hz"
                                } else {
                                    ""
                                },
                            ).filter { it.isNotBlank() }
                                .joinToString(" · "),
                        )
                        if (af.bitrate > 0) {
                            SheetInfoRow(
                                "Audio bitrate",
                                PlaybackStats.formatKbps(af.bitrate / 1000),
                            )
                        }
                    }
                    SheetInfoRow(
                        "Buffer ahead",
                        PlaybackStats.formatSeconds(
                            (bufferedMs - positionMs).coerceAtLeast(0L)
                        ) + " (${player.bufferedPercentage}%)",
                    )
                    if (bandwidthKbps > 0) {
                        SheetInfoRow(
                            "Network (est.)",
                            "~" + PlaybackStats.formatKbps(bandwidthKbps),
                        )
                    }
                    if (droppedFramesTotal > 0) {
                        SheetInfoRow(
                            "Dropped frames", "$droppedFramesTotal",
                        )
                    }
                    if (recoveryAttempt > 0) {
                        SheetInfoRow(
                            "Auto-recovery",
                            "$recoveryAttempt attempt(s) this incident",
                        )
                    }
                    SheetInfoRow("Speed", "${speed}x")
                }
            },
            confirmButton = {
                TextButton(onClick = { showInfoDialog = false }) { Text(stringResource(R.string.action_close)) }
            },
        )
    }

    if (showMoreDialog) {
        // Tidy grouped More sheet (v1.2.94): icon rows in
        // labelled glass groups, values on the right — was a
        // flat busy list of text buttons.
        PlayerSheet(
            onDismissRequest = { showMoreDialog = false },
            title = {
                Column {
                    Text(
                        stringResource(R.string.player_more_options),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        request.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = NovaColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (request.type == ContentType.LIVE) {
                        MoreGroup("Live TV") {
                            if (liveChannels.isNotEmpty()) {
                                MoreRow(
                                    Icons.Filled.List,
                                    "Channel list",
                                    "Logos · now/next · search",
                                ) {
                                    showMoreDialog = false
                                    showChannelDrawer = true
                                }
                            }
                            currentLiveItem?.let { channel ->
                                if (channel.archiveDurationDays > 0) {
                                    MoreRow(
                                        Icons.Filled.History,
                                        "Catch-up",
                                        "${channel.archiveDurationDays} days archive",
                                    ) {
                                        showMoreDialog = false
                                        catchupChannel = channel
                                    }
                                    MoreRow(
                                        Icons.Filled.Replay,
                                        "Start Over",
                                        "Watch from the beginning",
                                    ) {
                                        showMoreDialog = false
                                        if (!onStartOver(
                                                channel, epgPrograms,
                                            )
                                        ) {
                                            gestureHint =
                                                "Start Over isn't available on this channel"
                                        }
                                    }
                                }
                            }
                            if (request.isCatchup) {
                                MoreRow(
                                    Icons.Filled.LiveTv, "Go Live",
                                    "Back to the live edge",
                                ) {
                                    showMoreDialog = false
                                    if (!onGoLive()) {
                                        gestureHint =
                                            "Couldn't go live — channel not in the catalog"
                                    }
                                }
                            }
                        }
                    }
                    MoreGroup("TV & sharing") {
                        MoreRow(
                            Icons.Filled.Cast, "Cast to TV",
                            "Samsung DLNA · Chromecast",
                        ) {
                            showMoreDialog = false
                            showCastDialog = true
                        }
                        MoreRow(
                            Icons.Filled.Groups, "Watch Together",
                            if (WatchTogetherSession.active) {
                                "Room ${wtSession.code}"
                            } else "Watch with friends",
                        ) {
                            showMoreDialog = false
                            showWatchTogether = true
                        }
                        MoreRow(
                            Icons.Filled.OpenInNew, "External player",
                            "Open in another app",
                        ) {
                            showMoreDialog = false
                            // Max-1: release the single
                            // connection before the other app
                            // opens the stream, or both fail.
                            if (stopLocalForHandoff("the external player")) {
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(
                                        Uri.parse(activePlaybackUrl), "video/*",
                                    )
                                    addFlags(
                                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                                    )
                                }
                                runCatching {
                                    context.startActivity(intent)
                                }.onFailure {
                                    // No external player: resume
                                    // here instead of a dead stop.
                                    loadPlaybackUrl(
                                        activePlaybackUrl, handoffResumeMs,
                                    )
                                    gestureHint =
                                        "No external player found — " +
                                            "resumed here"
                                }
                            }
                        }
                    }
                    if (!isLive) {
                        MoreGroup("Subtitles") {
                            MoreRow(
                                Icons.Filled.Search,
                                "Search subtitles online", "Arabic & more",
                            ) {
                                showMoreDialog = false
                                showSubtitleSearch = true
                            }
                            MoreRow(
                                Icons.Filled.ClosedCaption,
                                "Load subtitle file", ".srt · .vtt · .ass",
                            ) {
                                showMoreDialog = false
                                runCatching {
                                    subtitleLauncher.launch(arrayOf("*/*"))
                                }
                            }
                        }
                    }
                    MoreGroup("Playback") {
                        MoreRow(
                            Icons.Filled.Info, "Quality",
                            player.videoFormat?.let { vf ->
                                MediumLater.qualityLabel(
                                    vf.width, vf.height, vf.bitrate,
                                    vf.frameRate,
                                )
                            } ?: "Auto",
                        ) {
                            showMoreDialog = false
                            showQualityDialog = true
                        }
                        MoreRow(
                            Icons.Filled.Bedtime, "Sleep timer",
                            if (sleepAtEpisodeEnd) {
                                "End of episode"
                            } else if (sleepEndsAt > 0) {
                                val mins = ((sleepEndsAt -
                                    System.currentTimeMillis()) / 60_000)
                                    .coerceAtLeast(0)
                                "${mins}m left"
                            } else "Off",
                        ) {
                            showMoreDialog = false
                            showSleepDialog = true
                        }
                        MoreRow(
                            Icons.Filled.GraphicEq, "Equalizer", eqPreset,
                        ) {
                            showMoreDialog = false
                            showEqDialog = true
                        }
                        MoreRow(
                            Icons.Filled.Audiotrack, "Audio delay",
                            AudioDelayProcessor.label(audioDelayMs),
                        ) {
                            showMoreDialog = false
                            showAudioDelayDialog = true
                        }
                        MoreRow(
                            Icons.Filled.PhotoCamera, "Screenshot",
                            "Save to gallery",
                        ) {
                            showMoreDialog = false
                            showControls = false
                            takeScreenshot()
                        }
                        MoreRow(
                            Icons.Filled.Info, "Stats overlay",
                            if (statsOn) "On" else "Off",
                        ) {
                            statsOn = !statsOn
                            showMoreDialog = false
                        }
                        MoreRow(
                            Icons.Filled.Headphones,
                            "Background audio",
                            if (settings.backgroundAudio) {
                                "On · lock-screen controls"
                            } else {
                                "Off"
                            },
                        ) {
                            onToggleBackgroundAudio(
                                !settings.backgroundAudio
                            )
                            gestureHint = if (
                                !settings.backgroundAudio
                            ) {
                                "Background audio on — minimize or lock and keep listening"
                            } else {
                                "Background audio off"
                            }
                        }
                        if (!isLive) {
                            MoreRow(
                                Icons.Filled.Subtitles,
                                "Arabic subtitles on Samsung TV",
                                if (settings.dlnaArabicSubtitles) {
                                    "On · sent when casting"
                                } else {
                                    "Off"
                                },
                            ) {
                                onToggleDlnaArabicSubtitles(
                                    !settings.dlnaArabicSubtitles
                                )
                                gestureHint = if (
                                    !settings.dlnaArabicSubtitles
                                ) {
                                    "Arabic TV subtitles on — cast a movie or episode"
                                } else {
                                    "Arabic TV subtitles off"
                                }
                            }
                        }
                    }
                    MoreGroup("Title") {
                        MoreRow(
                            Icons.Filled.Info, "Stream info",
                            "Format · tracks · bitrate",
                        ) {
                            showMoreDialog = false
                            showInfoDialog = true
                        }
                        if (!isLive) {
                            MoreRow(
                                Icons.Filled.Download, "Download",
                                "Watch offline",
                            ) {
                                showMoreDialog = false
                                // Max-1: downloading while
                                // streaming burns two connections
                                // and kills both. Stop local
                                // first (Play resumes here).
                                if (!stopLocalForHandoff("the download")) {
                                    return@MoreRow
                                }
                                onDownload(
                                    request.copy(
                                        url = activePlaybackUrl,
                                        fallbackUrl =
                                            PlaybackRecovery.backupTarget(
                                                activePlaybackUrl,
                                                request.url,
                                                request.fallbackUrl,
                                            ) ?: "",
                                    )
                                )
                            }
                        }
                        if (request.liveSiblings.size > 1) {
                            MoreRow(
                                Icons.Filled.Dialpad,
                                "Go to channel number", "",
                            ) {
                                showMoreDialog = false
                                showKeypad = true
                            }
                            MoreRow(
                                Icons.Filled.History, "Last channel", "",
                            ) {
                                showMoreDialog = false
                                markPendingCastNav()
                                onLastChannel()
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMoreDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }

    // Channel drawer (Batch B): slides over the live player;
    // selecting replaces the current request (max-1 safe).
    AnimatedVisibility(
        visible = showChannelDrawer,
        enter = fadeIn(AnimationPrefs.springSpec()) +
            slideInHorizontally(AnimationPrefs.springSpec()) { -it },
        exit = fadeOut(AnimationPrefs.springSpec()) +
            slideOutHorizontally(AnimationPrefs.springSpec()) { -it },
    ) {
        ChannelDrawerPanel(
            channels = liveChannels,
            categories = liveCategories,
            currentChannelId = request.itemId,
            favoriteIds = favoriteLiveIds,
            recentIds = recentLiveIds,
            onFetchEpg = onFetchEpg,
            onSelect = { channel ->
                showChannelDrawer = false
                if (channel.id != request.itemId ||
                    request.isCatchup
                ) {
                    markPendingCastNav()
                    onSelectChannel(channel)
                }
            },
            onToggleFavorite = onToggleFavoriteChannel,
            onCatchup = { channel ->
                showChannelDrawer = false
                catchupChannel = channel
            },
            onDismiss = { showChannelDrawer = false },
        )
    }

    // Catch-up browser (Batch B).
    catchupChannel?.let { channel ->
        CatchupSheet(
            channel = channel,
            programs = catchupPrograms,
            isCurrentCatchup = request.isCatchup &&
                request.itemId == channel.id,
            onPlayProgram = { program ->
                markPendingCastNav()
                if (onCatchupProgram(channel, program)) {
                    catchupChannel = null
                } else {
                    gestureHint =
                        "That programme isn't available in catch-up"
                }
            },
            onStartOver = {
                if (onStartOver(
                        channel, catchupPrograms.orEmpty(),
                    )
                ) {
                    catchupChannel = null
                } else {
                    gestureHint =
                        "Start Over isn't available on this channel"
                }
            },
            onGoLive = {
                if (onGoLive()) {
                    catchupChannel = null
                } else {
                    gestureHint =
                        "Couldn't go live — channel not in the catalog"
                }
            },
            onDismiss = { catchupChannel = null },
        )
    }

    if (showAudioDelayDialog) {
        PlayerSheet(
            onDismissRequest = { showAudioDelayDialog = false },
            title = { Text("Audio delay / lip-sync") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(NovaColors.InkCardSoft)
                            .border(
                                1.dp, NovaColors.glassBorderSoft,
                                RoundedCornerShape(18.dp),
                            )
                            .padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            AudioDelayProcessor.label(audioDelayMs),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = NovaColors.TextPrimary,
                        )
                    }
                    Text(
                        "Positive = audio later, negative = audio earlier. " +
                            "Saved for this title. Applies to decoded audio; " +
                            "HDMI passthrough bypasses it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NovaColors.TextSecondary,
                    )
                    Slider(
                        value = audioDelayMs.toFloat(),
                        onValueChange = {
                            audioDelayMs = AudioDelayProcessor.clamp(
                                (it / 50f).toLong() * 50L
                            )
                        },
                        valueRange = -2000f..2000f,
                        steps = 79,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NovaChip(
                            label = "-50 ms", selected = false,
                            modifier = Modifier.weight(1f),
                            fillWidth = true,
                        ) {
                            audioDelayMs = AudioDelayProcessor.clamp(
                                audioDelayMs - 50L
                            )
                        }
                        NovaChip(
                            label = "Reset",
                            selected = audioDelayMs == 0L,
                            modifier = Modifier.weight(1f),
                            fillWidth = true,
                        ) { audioDelayMs = 0L }
                        NovaChip(
                            label = "+50 ms", selected = false,
                            modifier = Modifier.weight(1f),
                            fillWidth = true,
                        ) {
                            audioDelayMs = AudioDelayProcessor.clamp(
                                audioDelayMs + 50L
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    audioDelayProcessor.delayMs = audioDelayMs
                    delayPrefs.edit().putLong(delayKey, audioDelayMs).apply()
                    if ((audioDelayMs != 0L) != useDelayProcessor) {
                        // Crossing zero rebuilds the player with/without
                        // the processor, resuming at this position.
                        rebuildResumeMs = runCatching {
                            player.currentPosition
                        }.getOrDefault(0L).coerceAtLeast(0L)
                        useDelayProcessor = audioDelayMs != 0L
                    } else {
                        // Flush so the processor re-applies its
                        // silence/drop immediately — live included
                        // (structural phase: live delay used to
                        // wait for the next zap/seek). Live seeks
                        // to the live edge; VOD to its own spot.
                        if (isLive) {
                            player.seekToDefaultPosition()
                        } else {
                            player.seekTo(player.currentPosition)
                        }
                    }
                    gestureHint = "Audio delay " +
                        AudioDelayProcessor.label(audioDelayMs)
                    showAudioDelayDialog = false
                }) { Text("Apply") }
            },
        )
    }

    if (showSubtitleSearch) {
        PlayerSheet(
            onDismissRequest = { showSubtitleSearch = false },
            title = { Text("Search subtitles online") },
            text = {
                Column(
                    modifier = Modifier
                        .height(460.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        "Free search via TheSubtitleDB, no account. " +
                            "Tap a result to download and apply it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NovaColors.TextSecondary,
                    )
                    Spacer(Modifier.height(8.dp))
                    SubtitleSearch.LANGUAGES.chunked(4)
                        .forEach { row ->
                            Row(
                                horizontalArrangement =
                                    Arrangement.spacedBy(6.dp),
                            ) {
                                row.forEach { (code, name) ->
                                    NovaChip(
                                        label = name,
                                        selected =
                                            subtitleLanguage == code,
                                        modifier = Modifier.weight(1f),
                                        fillWidth = true,
                                    ) {
                                        subtitleLanguage = code
                                        saveSession {
                                            it.copy(
                                                subtitleLanguage = code,
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                    Text(
                        "Subtitle size: ${subtitleSizeSp}sp · " +
                            "delay: " +
                            PlaybackRecovery.subtitleDelayLabel(
                                subtitleDelayMs
                            ),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NovaChip(
                            label = "Size -", selected = false,
                            modifier = Modifier.weight(1f),
                            fillWidth = true,
                        ) {
                            subtitleSizeSp = (subtitleSizeSp - 2).coerceAtLeast(12)
                            saveSession { it.copy(subtitleSizeSp = subtitleSizeSp) }
                        }
                        NovaChip(
                            label = "Size +", selected = false,
                            modifier = Modifier.weight(1f),
                            fillWidth = true,
                        ) {
                            subtitleSizeSp = (subtitleSizeSp + 2).coerceAtMost(32)
                            saveSession { it.copy(subtitleSizeSp = subtitleSizeSp) }
                        }
                        NovaChip(
                            label = "Delay -", selected = false,
                            modifier = Modifier.weight(1f),
                            fillWidth = true,
                        ) {
                            setSubtitleDelay(subtitleDelayMs - 250L)
                        }
                        NovaChip(
                            label = "Delay +", selected = false,
                            modifier = Modifier.weight(1f),
                            fillWidth = true,
                        ) {
                            setSubtitleDelay(subtitleDelayMs + 250L)
                        }
                    }
                    GradientButton(
                        text = if (subtitleBusy) {
                            "Searching…"
                        } else {
                            "Search subtitles"
                        },
                        icon = Icons.Filled.Search,
                        enabled = !subtitleBusy,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            subtitleBusy = true
                            subtitleStatus = "Searching…"
                            subtitleResults = emptyList()
                            playerScope.launch {
                                runCatching {
                                    val episode = request.episodes
                                        .getOrNull(request.episodeIndex)
                                    val item = StreamItem(
                                        id = request.seriesId.ifBlank {
                                            request.itemId
                                        },
                                        name = request.seriesName.ifBlank {
                                            request.title.substringBefore(" —")
                                        },
                                        icon = request.icon,
                                        type = request.type,
                                        releaseDate = request.seriesReleaseDate,
                                    )
                                    val imdbId = runCatching {
                                        ImdbRatings.ensureImdbId(item)
                                    }.getOrNull()
                                    SubtitleSearch.search(
                                        title = item.name,
                                        language = subtitleLanguage,
                                        imdbId = imdbId,
                                        season = episode?.season,
                                        episode = episode?.episodeNum,
                                    )
                                }.onSuccess { results ->
                                    subtitleResults = results
                                    subtitleStatus = if (results.isEmpty()) {
                                        "No subtitles found for this title/language."
                                    } else {
                                        "${results.size} subtitles found"
                                    }
                                }.onFailure { error ->
                                    subtitleStatus =
                                        "Search failed: ${error.message ?: "network"}"
                                }
                                subtitleBusy = false
                            }
                        },
                    )
                    if (subtitleStatus.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            subtitleStatus,
                            style = MaterialTheme.typography.bodySmall,
                            color = NovaColors.TextSecondary,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    subtitleResults.forEach { result ->
                        val isApplied = externalActive &&
                            appliedSubtitleUri.isNotBlank() &&
                                result.downloadUrl == lastSubtitleUrl
                        val isRetained = !externalActive &&
                            appliedSubtitleUri.isNotBlank() &&
                            result.downloadUrl == lastSubtitleUrl
                        SheetOption(
                            label = result.label,
                            subtitle = when {
                                isApplied -> "Selected · now showing"
                                isRetained ->
                                    "Downloaded · tap to show again"
                                else -> ""
                            },
                            icon = Icons.Filled.ClosedCaption,
                            selected = isApplied,
                            enabled = !subtitleBusy,
                        ) {
                            subtitleBusy = true
                            subtitleStatus = "Downloading…"
                            playerScope.launch {
                                val applied = applyOnlineSubtitle(result)
                                if (applied) {
                                    gestureHint = "Subtitle applied"
                                    showSubtitleSearch = false
                                } else {
                                    subtitleStatus =
                                        "Download failed — check " +
                                            "your connection and retry"
                                }
                                subtitleBusy = false
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSubtitleSearch = false }) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }

    if (showCastDialog) {
        // Simple cast sheet (v1.2.96): when connected, ONLY the
        // TV + controls; device search and Chromecast appear only
        // before connecting. Diagnostics collapsed behind Details.
        // The v1.2.95 sheet showed everything at once — busy.
        LaunchedEffect(showCastDialog) {
            if (dlnaDevices.isEmpty() && dlnaDevice == null && !dlnaBusy) {
                dlnaBusy = true
                dlnaStatus = "Searching for TVs…"
                runCatching { Dlna.discover(context) }
                    .onSuccess { devices ->
                        dlnaDevices = devices
                        dlnaStatus = if (devices.isEmpty()) {
                            "No TV found — same Wi-Fi as the TV?"
                        } else ""
                    }
                    .onFailure {
                        dlnaStatus = "Search failed — tap Find TVs."
                    }
                dlnaBusy = false
            }
        }
        PlayerSheet(
            onDismissRequest = { showCastDialog = false },
            title = {
                Column {
                    Text(
                        "Cast to TV",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        request.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = NovaColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val connected = dlnaDevice
                    if (connected != null) {
                        // ---- Connected: TV + controls only ----
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                verticalArrangement =
                                    Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    verticalAlignment =
                                        Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .clip(CircleShape)
                                            .background(
                                                NovaColors.accentGradient,
                                            ),
                                        contentAlignment =
                                            Alignment.Center,
                                    ) {
                                        Icon(
                                            Icons.Filled.Cast,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            connected.name,
                                            fontWeight = FontWeight.ExtraBold,
                                            maxLines = 1,
                                            overflow =
                                                TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            if (dlnaPlaying) {
                                                "Playing on TV · you can " +
                                                    "minimize the app"
                                            } else {
                                                "Paused on TV"
                                            },
                                            style = MaterialTheme
                                                .typography.bodySmall,
                                            color =
                                                NovaColors.TextSecondary,
                                            maxLines = 1,
                                            overflow =
                                                TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                CastControls(
                                    positionMs = dlnaPositionMs,
                                    durationMs = dlnaDurationMs,
                                    volume = dlnaVolume / 100f,
                                    isPlaying = dlnaPlaying,
                                    seekBusy = dlnaSeekBusy,
                                    onVolume = { dlnaVolume = it * 100f },
                                    onVolumeFinished = {
                                        playerScope.launch {
                                            runCatching {
                                                Dlna.setVolume(
                                                    connected,
                                                    dlnaVolume.toInt(),
                                                )
                                            }.onFailure {
                                                dlnaStatus =
                                                    "Volume not supported " +
                                                        "by this TV"
                                            }
                                        }
                                    },
                                    onTogglePlayPause = {
                                        toggleDlnaPlayPause()
                                    },
                                    onSeekBy = { delta ->
                                        requestDlnaSeekBy(delta)
                                    },
                                    onSeekTo = { target ->
                                        requestDlnaSeek(target)
                                    },
                                    hasPrevEpisode =
                                        request.type ==
                                            ContentType.SERIES &&
                                            request.episodeIndex > 0,
                                    hasNextEpisode =
                                        request.type ==
                                            ContentType.SERIES &&
                                            request.episodeIndex in
                                            0 until
                                            request.episodes
                                                .lastIndex,
                                    onPrevEpisode = {
                                        showCastDialog = false
                                        navEpisode(-1)
                                    },
                                    onNextEpisode = {
                                        showCastDialog = false
                                        navEpisode(1)
                                    },
                                    channelNames = if (isLive) {
                                        request.liveSiblings
                                            .map { it.name }
                                    } else {
                                        emptyList()
                                    },
                                    currentChannelIndex =
                                        request.liveSiblings
                                            .indexOfFirst {
                                                it.id == request.itemId
                                            },
                                    onPrevChannel = {
                                        showCastDialog = false
                                        navZap(-1)
                                    },
                                    onNextChannel = {
                                        showCastDialog = false
                                        navZap(1)
                                    },
                                    onSelectChannel = { index ->
                                        showCastDialog = false
                                        navZapIndex(index + 1)
                                    },
                                    onStop = {
                                        val stopToken = castToken
                                        val stopMismatch =
                                            dlnaTitleMismatch
                                        if (stopToken == null ||
                                            CastGate.isCurrent(stopToken)
                                        ) {
                                            DlnaRelay.markCastStopping()
                                        }
                                        playerScope.launch {
                                            val (pos, dur) = runCatching {
                                                Dlna.effectivePositionInfo(
                                                    connected,
                                                )
                                            }.getOrDefault(
                                                DlnaRelay.lastPositionMs to
                                                    DlnaRelay.lastDurationMs,
                                            )
                                            if (stopToken != null &&
                                                !CastGate.isCurrent(
                                                    stopToken,
                                                )
                                            ) {
                                                // Stale stop: a newer
                                                // cast owns the TV.
                                                return@launch
                                            }
                                            runCatching {
                                                Dlna.stop(connected)
                                            }
                                            releaseCast(stopToken)
                                            // Clear the UI owner
                                            // first so the progress
                                            // poll cannot also try
                                            // to resume the phone.
                                            dlnaDevice = null
                                            dlnaTitleMismatch = false
                                            DlnaRelay.stop(
                                                preserveEnded = true,
                                            )
                                            DlnaCastService.stop(context)
                                            if (!stopMismatch &&
                                                !isLive && pos > 0
                                            ) {
                                                saveContinueState.value(
                                                    pos,
                                                    dur.coerceAtLeast(
                                                        durationMs,
                                                    ),
                                                )
                                            }
                                            val ownPos = if (
                                                stopMismatch
                                            ) {
                                                request.resumePositionMs
                                            } else {
                                                pos
                                            }
                                            player.prepare()
                                            if (!isLive && ownPos > 0) {
                                                exactPhoneSeekTo(ownPos)
                                            }
                                            player.play()
                                            dlnaPositionMs = 0L
                                            dlnaDurationMs = 0L
                                            dlnaStatus =
                                                "Back on your phone"
                                        }
                                    },
                                )
                                if (dlnaStatus.isNotBlank()) {
                                    Text(
                                        dlnaStatus,
                                        style = MaterialTheme.typography
                                            .bodySmall,
                                        color = NovaColors.TextSecondary,
                                    )
                                }
                                // Battery exemption: without it
                                // Android/ColorOS can freeze the
                                // relay in the background and the
                                // TV loses its stream. One tap,
                                // only shown while not exempt.
                                val batteryExempt = remember(
                                    showCastDialog,
                                ) {
                                    runCatching {
                                        context.getSystemService(
                                            PowerManager::class.java,
                                        )?.isIgnoringBatteryOptimizations(
                                            context.packageName,
                                        ) == true
                                    }.getOrDefault(true)
                                }
                                if (!batteryExempt) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(
                                                RoundedCornerShape(16.dp),
                                            )
                                            .background(
                                                NovaColors.InkCardSoft,
                                            )
                                            .border(
                                                1.dp,
                                                NovaColors.Cyan
                                                    .copy(alpha = 0.5f),
                                                RoundedCornerShape(16.dp),
                                            )
                                            .clickable {
                                                runCatching {
                                                    context.startActivity(
                                                        Intent(
                                                            Settings
                                                                .ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                                            Uri.parse(
                                                                "package:" +
                                                                    context
                                                                        .packageName,
                                                            ),
                                                        ),
                                                    )
                                                }
                                            }
                                            .padding(
                                                horizontal = 14.dp,
                                                vertical = 12.dp,
                                            ),
                                        verticalAlignment =
                                            Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    NovaColors
                                                        .accentGradient,
                                                ),
                                            contentAlignment =
                                                Alignment.Center,
                                        ) {
                                            Icon(
                                                Icons.Filled.Bolt,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier =
                                                    Modifier.size(22.dp),
                                            )
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                "Keep cast stable " +
                                                    "in background",
                                                fontWeight =
                                                    FontWeight.Bold,
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                            Text(
                                                "Allow Streamora to " +
                                                    "ignore battery " +
                                                    "limits while casting",
                                                style = MaterialTheme
                                                    .typography.bodySmall,
                                                color = NovaColors
                                                    .TextSecondary,
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(
                                                    RoundedCornerShape(50),
                                                )
                                                .background(
                                                    NovaColors
                                                        .accentGradient,
                                                )
                                                .padding(
                                                    horizontal = 16.dp,
                                                    vertical = 8.dp,
                                                ),
                                            contentAlignment =
                                                Alignment.Center,
                                        ) {
                                            Text(
                                                "Allow",
                                                color = Color.White,
                                                fontWeight =
                                                    FontWeight.ExtraBold,
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        // ---- Not connected: pick a TV ----
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                verticalArrangement =
                                    Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    "Samsung TV · DLNA",
                                    style = MaterialTheme.typography
                                        .titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                                Dlna.formatWarning(
                                    request.url, request.ext,
                                )?.let {
                                    Text(
                                        it,
                                        style = MaterialTheme.typography
                                            .bodySmall,
                                        color = NovaColors.Gold,
                                    )
                                }
                                dlnaDevices.forEach { device ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(18.dp))
                                            .background(
                                                NovaColors.InkCardSoft,
                                            )
                                            .border(
                                                1.dp,
                                                NovaColors.Magenta
                                                    .copy(alpha = 0.55f),
                                                RoundedCornerShape(18.dp),
                                            )
                                            .clickable(
                                                enabled = !dlnaBusy &&
                                                    castToken == null,
                                            ) {
                                                dlnaBusy = true
                                                dlnaStatus =
                                                    "Sending to " +
                                                        "${device.name}…"
                                                // Exact resume spot:
                                                // live TV position if
                                                // this title was
                                                // already casting,
                                                // else the player's
                                                // spot, else the
                                                // saved resume point
                                                // (casting before the
                                                // player is ready
                                                // used to send 0 and
                                                // restart the title).
                                                val startPos = maxOf(
                                                    player.currentPosition
                                                        .coerceAtLeast(0L),
                                                    positionMs,
                                                    if (
                                                        DlnaRelay
                                                            .castTitle ==
                                                            request.title
                                                    ) {
                                                        DlnaRelay
                                                            .lastPositionMs
                                                    } else 0L,
                                                ).takeIf { it > 0L }
                                                    ?: request
                                                        .resumePositionMs
                                                val castClaim =
                                                    claimCast(
                                                        CastOwnership
                                                            .Owner.DLNA,
                                                    )
                                                // One cast owner:
                                                // Chromecast stops
                                                // before DLNA starts.
                                                if (CastOwnership
                                                        .mustStopOther(
                                                            CastOwnership
                                                                .Owner
                                                                .DLNA,
                                                            dlnaDevice !=
                                                                null,
                                                            castActive,
                                                        )
                                                ) {
                                                    CastSupport
                                                        .disconnect(
                                                            context,
                                                        )
                                                    castActive = false
                                                }
                                                // Free the server
                                                // connection BEFORE the
                                                // TV fetches (max-1).
                                                player.pause()
                                                player.stop()
                                                val relay = DlnaRelay.start(
                                                    context = context,
                                                    upstreamUrl =
                                                        activePlaybackUrl,
                                                    ext = request.ext,
                                                    userAgent = settings
                                                        .effectiveUserAgent(),
                                                    headers =
                                                        request.httpHeaders,
                                                    isLive = isLive,
                                                )
                                                // Foreground service
                                                // owns the cast from
                                                // here: minimizing the
                                                // app can't kill it.
                                                DlnaRelay.attachCast(
                                                    device, request.title,
                                                    durationMs,
                                                    ext = request.ext,
                                                    posterUrl =
                                                        request.icon,
                                                    isLive = isLive,
                                                )
                                                DlnaRelay.progressSaver =
                                                    { pos, dur ->
                                                        saveContinueState
                                                            .value(pos, dur)
                                                    }
                                                DlnaCastService.start(
                                                    context, device.name,
                                                    request.title,
                                                )
                                                dlnaDiagnostics = ""
                                                playerScope.launch {
                                                    // Arabic sidecar
                                                    // (opt-in): resolve
                                                    // before the TV
                                                    // fetches; failure
                                                    // casts without it.
                                                    val srtBytes =
                                                        dlnaArabicSrtBytes()
                                                    if (!CastGate
                                                            .isCurrent(
                                                                castClaim,
                                                            )
                                                    ) {
                                                        dlnaBusy = false
                                                        return@launch
                                                    }
                                                    DlnaRelay.setSubtitle(
                                                        srtBytes
                                                    )
                                                    val subtitleNote = when {
                                                        srtBytes != null ->
                                                            "Arabic subtitles sent to TV — turn subtitles on with the TV remote if needed"
                                                        settings.dlnaArabicSubtitles &&
                                                            !isLive ->
                                                            "Casting without Arabic subtitles — none found"
                                                        else -> ""
                                                    }
                                                    runCatching {
                                                        Dlna.playOn(
                                                            device = device,
                                                            url =
                                                                activePlaybackUrl,
                                                            relayUrl = relay
                                                                ?.url
                                                                .orEmpty(),
                                                            ext = request.ext,
                                                            title =
                                                                request.title,
                                                            posterUrl =
                                                                request.icon,
                                                            startMs = startPos,
                                                            isLive = isLive,
                                                            durationMs =
                                                                durationMs,
                                                            subtitleUrl =
                                                                DlnaRelay
                                                                    .subtitleUrl(),
                                                        )
                                                    }.onSuccess { resumed ->
                                                        if (!CastGate
                                                                .isCurrent(
                                                                    castClaim,
                                                                )
                                                        ) {
                                                            dlnaBusy =
                                                                false
                                                            return@launch
                                                        }
                                                        DlnaRelay
                                                            .markCastLive()
                                                        dlnaDiagnostics =
                                                            DlnaRelay
                                                                .diagnostics()
                                                        dlnaDevice = device
                                                        dlnaPlaying = true
                                                        dlnaPositionMs =
                                                            startPos
                                                        DlnaRelay
                                                            .lastPositionMs =
                                                            startPos
                                                        if (durationMs > 0L) {
                                                            dlnaDurationMs =
                                                                durationMs
                                                            DlnaRelay
                                                                .lastDurationMs =
                                                                durationMs
                                                        }
                                                        dlnaStatus =
                                                            if (resumed) {
                                                                subtitleNote
                                                            } else {
                                                                "Started over " +
                                                                    "on TV" +
                                                                    if (subtitleNote.isNotBlank()) {
                                                                        " • $subtitleNote"
                                                                    } else {
                                                                        ""
                                                                    }
                                                            }
                                                    }.onFailure { error ->
                                                        if (!CastGate
                                                                .isCurrent(
                                                                    castClaim,
                                                                )
                                                        ) {
                                                            dlnaBusy =
                                                                false
                                                            return@launch
                                                        }
                                                        releaseCast(
                                                            castClaim,
                                                        )
                                                        dlnaDiagnostics =
                                                            DlnaRelay
                                                                .diagnostics()
                                                        DlnaRelay.stop()
                                                        DlnaCastService
                                                            .stop(context)
                                                        dlnaStatus =
                                                            error.message
                                                                ?: "TV " +
                                                                "rejected " +
                                                                "the stream"
                                                        player.prepare()
                                                        if (startPos > 0) {
                                                            exactPhoneSeekTo(
                                                                startPos,
                                                            )
                                                        }
                                                        player.play()
                                                    }
                                                    dlnaBusy = false
                                                }
                                            }
                                            .padding(
                                                horizontal = 16.dp,
                                                vertical = 14.dp,
                                            ),
                                        verticalAlignment =
                                            Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            Icons.Filled.Cast,
                                            contentDescription = null,
                                            tint = NovaColors.Cyan,
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Text(
                                            device.name,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow =
                                                TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            "Tap to play",
                                            style = MaterialTheme
                                                .typography.bodySmall,
                                            color = NovaColors.Cyan,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                                Row(
                                    verticalAlignment =
                                        Alignment.CenterVertically,
                                    horizontalArrangement =
                                        Arrangement.spacedBy(10.dp),
                                ) {
                                    if (dlnaBusy) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = NovaColors.Cyan,
                                        )
                                    }
                                    TextButton(
                                        enabled = !dlnaBusy,
                                        onClick = {
                                            dlnaBusy = true
                                            dlnaStatus =
                                                "Searching for TVs…"
                                            playerScope.launch {
                                                runCatching {
                                                    Dlna.discover(context)
                                                }.onSuccess { devices ->
                                                    dlnaDevices = devices
                                                    dlnaStatus =
                                                        if (
                                                            devices.isEmpty()
                                                        ) {
                                                            "No TV found — " +
                                                                "same Wi-Fi?"
                                                        } else ""
                                                }.onFailure {
                                                    dlnaStatus =
                                                        "Search failed — " +
                                                            "retry."
                                                }
                                                dlnaBusy = false
                                            }
                                        },
                                    ) {
                                        Text(
                                            if (dlnaDevices.isEmpty()) {
                                                "Find TVs"
                                            } else "Search again",
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                    if (dlnaStatus.isNotBlank()) {
                                        Text(
                                            dlnaStatus,
                                            style = MaterialTheme
                                                .typography.bodySmall,
                                            color =
                                                NovaColors.TextSecondary,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                        // ---- Chromecast (compact) ----
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                verticalArrangement =
                                    Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    verticalAlignment =
                                        Alignment.CenterVertically,
                                    horizontalArrangement =
                                        Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            "Chromecast",
                                            style = MaterialTheme
                                                .typography.titleMedium,
                                            fontWeight =
                                                FontWeight.ExtraBold,
                                        )
                                        Text(
                                            "For Chromecast and Google TV.",
                                            style = MaterialTheme
                                                .typography.bodySmall,
                                            color =
                                                NovaColors.TextSecondary,
                                        )
                                    }
                                    CastButton()
                                    TextButton(
                                        enabled = !dlnaBusy &&
                                            castToken == null,
                                        onClick = {
                                        val session = CastSupport
                                            .currentSession(context)
                                        if (session == null) {
                                            castStatus =
                                                "Tap the Cast icon and " +
                                                    "choose a device first."
                                        } else {
                                            // One cast owner: DLNA
                                            // stops before Chromecast
                                            // starts (max-1 too).
                                            if (CastOwnership
                                                    .mustStopOther(
                                                        CastOwnership
                                                            .Owner
                                                            .CHROMECAST,
                                                        dlnaDevice != null,
                                                        castActive,
                                                    )
                                            ) {
                                                DlnaRelay.stop(
                                                    preserveEnded = true,
                                                )
                                                DlnaCastService
                                                    .stop(context)
                                                dlnaDevice = null
                                            }
                                            val castClaim = claimCast(
                                                CastOwnership.Owner
                                                    .CHROMECAST,
                                            )
                                            val castStartMs =
                                                player.currentPosition
                                            player.pause(); player.stop()
                                            CastSupport.load(
                                                session = session,
                                                url = activePlaybackUrl,
                                                title = request.title,
                                                posterUrl = request.icon,
                                                ext = request.ext,
                                                isLive = isLive,
                                                startMs = castStartMs,
                                                subtitleUrl =
                                                    lastSubtitleUrl,
                                                subtitleLanguage =
                                                    lastSubtitleLanguage,
                                            ) { ok, message ->
                                                if (!CastGate.isCurrent(
                                                        castClaim,
                                                    )
                                                ) {
                                                    return@load
                                                }
                                                castActive = ok
                                                castStatus = message
                                                if (!ok) {
                                                    releaseCast(
                                                        castClaim,
                                                    )
                                                    player.prepare()
                                                    if (!isLive &&
                                                        castStartMs > 0
                                                    ) {
                                                        exactPhoneSeekTo(
                                                            castStartMs,
                                                        )
                                                    }
                                                    player.play()
                                                }
                                            }
                                            castStatus = "Sending to " +
                                                CastSupport
                                                    .deviceName(session)
                                                    .ifBlank { "TV" } + "…"
                                        }
                                    }) {
                                        Text(
                                            "Send",
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                                CastSupport.formatWarning(
                                    request.url, request.ext,
                                )?.let {
                                    Text(
                                        it,
                                        style = MaterialTheme.typography
                                            .bodySmall,
                                        color = NovaColors.Gold,
                                    )
                                }
                                if (castStatus.isNotBlank()) {
                                    Text(
                                        castStatus,
                                        style = MaterialTheme.typography
                                            .bodySmall,
                                        color = NovaColors.TextSecondary,
                                    )
                                }
                                if (castActive) {
                                    CastControls(
                                        positionMs = positionMs,
                                        durationMs = durationMs,
                                        volume = castVolume,
                                        isPlaying = castPlaying,
                                        seekBusy = false,
                                        onVolume = { value ->
                                            castVolume = value
                                            CastSupport
                                                .currentSession(context)
                                                ?.let {
                                                    CastSupport.setVolume(
                                                        it,
                                                        value.toDouble(),
                                                    )
                                                }
                                        },
                                        onVolumeFinished = {},
                                        onTogglePlayPause = {
                                            castPlaying = !castPlaying
                                            CastSupport
                                                .currentSession(context)
                                                ?.let {
                                                    if (castPlaying) {
                                                        CastSupport.play(it)
                                                    } else {
                                                        CastSupport.pause(it)
                                                    }
                                                }
                                        },
                                        onSeekBy = { delta ->
                                            CastSupport
                                                .currentSession(context)
                                                ?.let { session ->
                                                    CastSupport.seek(
                                                        session,
                                                        (CastSupport
                                                            .positionMs(
                                                                session,
                                                            ) + delta)
                                                            .coerceAtLeast(
                                                                0L,
                                                            ),
                                                    )
                                                }
                                        },
                                        onSeekTo = { target ->
                                            CastSupport
                                                .currentSession(context)
                                                ?.let { session ->
                                                    CastSupport.seek(
                                                        session, target,
                                                    )
                                                }
                                        },
                                        onStop = {
                                            val stopToken = castToken
                                            val stopMismatch =
                                                castTitleMismatch
                                            if (stopToken != null &&
                                                !CastGate.isCurrent(
                                                    stopToken,
                                                )
                                            ) {
                                                castActive = false
                                            } else {
                                                val session = CastSupport
                                                    .currentSession(
                                                        context,
                                                    )
                                                val pos = session?.let {
                                                    CastSupport
                                                        .positionMs(it)
                                                } ?: 0L
                                                session?.let {
                                                    CastSupport.stop(it)
                                                }
                                                releaseCast(stopToken)
                                                castTitleMismatch = false
                                                if (!stopMismatch &&
                                                    !isLive && pos > 0
                                                ) {
                                                    saveContinueState
                                                        .value(
                                                            pos, durationMs,
                                                        )
                                                }
                                                val ownPos = if (
                                                    stopMismatch
                                                ) {
                                                    request
                                                        .resumePositionMs
                                                } else {
                                                    pos
                                                }
                                                player.prepare()
                                                if (!isLive &&
                                                    ownPos > 0
                                                ) {
                                                    exactPhoneSeekTo(ownPos)
                                                }
                                                player.play()
                                                castActive = false
                                                castStatus =
                                                    "Back on your phone"
                                            }
                                        },
                                    )
                                    Row(
                                        horizontalArrangement =
                                            Arrangement.spacedBy(8.dp),
                                    ) {
                                        if (
                                            request.episodes.isNotEmpty() &&
                                            request.episodeIndex in
                                            0 until
                                            request.episodes.lastIndex
                                        ) {
                                            TextButton(onClick = {
                                                showCastDialog = false
                                                navEpisode(1)
                                            }) {
                                                Text("Cast next episode")
                                            }
                                        }
                                        TextButton(onClick = {
                                            val stopToken = castToken
                                            val stopMismatch =
                                                castTitleMismatch
                                            if (stopToken == null ||
                                                CastGate.isCurrent(
                                                    stopToken,
                                                )
                                            ) {
                                                val (pos, dur) =
                                                    currentPersistProgress()
                                                if (!stopMismatch &&
                                                    !isLive && pos > 0
                                                ) {
                                                    saveContinueState
                                                        .value(pos, dur)
                                                }
                                                releaseCast(stopToken)
                                                castTitleMismatch = false
                                                CastSupport
                                                    .disconnect(context)
                                                val ownPos = if (
                                                    stopMismatch
                                                ) {
                                                    request
                                                        .resumePositionMs
                                                } else {
                                                    pos
                                                }
                                                player.prepare()
                                                if (!isLive &&
                                                    ownPos > 0
                                                ) {
                                                    exactPhoneSeekTo(ownPos)
                                                }
                                                player.play()
                                            }
                                            castActive = false
                                            castStatus = "Disconnected"
                                        }) { Text("Disconnect") }
                                    }
                                }
                            }
                        }
                    }
                    // ---- Diagnostics, collapsed by default ----
                    if (dlnaDiagnostics.isNotBlank()) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        showDlnaDiagnostics =
                                            !showDlnaDiagnostics
                                    }
                                    .padding(
                                        horizontal = 8.dp, vertical = 6.dp,
                                    ),
                                verticalAlignment =
                                    Alignment.CenterVertically,
                            ) {
                                Text(
                                    "Details",
                                    style = MaterialTheme.typography
                                        .labelMedium,
                                    color = NovaColors.TextSecondary,
                                )
                                Icon(
                                    if (showDlnaDiagnostics) {
                                        Icons.Filled.KeyboardArrowUp
                                    } else {
                                        Icons.Filled.KeyboardArrowDown
                                    },
                                    contentDescription = null,
                                    tint = NovaColors.TextSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            if (showDlnaDiagnostics) {
                                Text(
                                    dlnaDiagnostics,
                                    style = MaterialTheme.typography
                                        .bodySmall,
                                    color = NovaColors.TextSecondary,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(NovaColors.InkCardSoft)
                                        .padding(12.dp),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCastDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }

    if (showWatchTogether) {
        WatchTogetherSheet(
            onDismiss = { showWatchTogether = false },
            onRoomCreated = { code -> gestureHint = "Room $code created" },
        )
    }

    if (showKeypad) {
        var entered by remember { mutableStateOf("") }
        PlayerSheet(
            onDismissRequest = { showKeypad = false },
            title = { Text("Channel number") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        entered.ifBlank { "—" },
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        "1 – ${request.liveSiblings.size}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(12.dp))
                    listOf(
                        listOf("1", "2", "3"),
                        listOf("4", "5", "6"),
                        listOf("7", "8", "9"),
                        listOf("⌫", "0", "Go"),
                    ).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { key ->
                                Box(
                                    modifier = Modifier
                                        .size(width = 76.dp, height = 56.dp)
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(
                                            if (key == "Go") {
                                                NovaColors.accentGradient
                                            } else {
                                                androidx.compose.ui.graphics
                                                    .Brush.verticalGradient(
                                                        listOf(
                                                            NovaColors
                                                                .InkHighest,
                                                            NovaColors
                                                                .InkCardSoft,
                                                        ),
                                                    )
                                            },
                                        )
                                        .border(
                                            1.dp,
                                            NovaColors.glassBorderSoft,
                                            RoundedCornerShape(18.dp),
                                        )
                                        .clickable {
                                        when (key) {
                                            "⌫" -> entered = entered.dropLast(1)
                                            "Go" -> {
                                                entered.toIntOrNull()?.let { number ->
                                                    if (number in 1..request.liveSiblings.size) {
                                                        showKeypad = false
                                                        navZapIndex(number)
                                                    }
                                                }
                                            }
                                            else -> if (entered.length < 6) entered += key
                                        }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        key,
                                        style = MaterialTheme.typography
                                            .titleLarge,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = NovaColors.TextPrimary,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showKeypad = false }) { Text("Cancel") }
            },
        )
    }

    if (showQualityDialog) {
        val videoGroups = tracks?.groups?.filter {
            it.type == C.TRACK_TYPE_VIDEO
        } ?: emptyList()
        PlayerSheet(
            onDismissRequest = { showQualityDialog = false },
            title = { Text("Quality") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SheetOption(
                        label = "Auto",
                        subtitle = "Best quality the stream offers",
                        icon = Icons.Filled.Info,
                    ) {
                        player.trackSelectionParameters =
                            player.trackSelectionParameters.buildUpon()
                                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                                .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
                                .build()
                        gestureHint = "Quality: Auto"
                        showQualityDialog = false
                    }
                    if (videoGroups.isEmpty() ||
                        videoGroups.all { it.length <= 1 }
                    ) {
                        Text(
                            "This stream has a single quality " +
                                "rendition, so there is nothing " +
                                "to switch between.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = NovaColors.TextSecondary,
                        )
                    }
                    videoGroups.forEach { group ->
                        for (i in 0 until group.length) {
                            val format = group.getTrackFormat(i)
                            SheetOption(
                                label = MediumLater.qualityLabel(
                                    format.width, format.height,
                                    format.bitrate, format.frameRate,
                                ),
                                subtitle = format.codecs.orEmpty(),
                                selected = group.isTrackSelected(i),
                                icon = Icons.Filled.Info,
                            ) {
                                player.trackSelectionParameters =
                                    player.trackSelectionParameters
                                        .buildUpon()
                                        .setOverrideForType(
                                            TrackSelectionOverride(
                                                group.mediaTrackGroup, i,
                                            )
                                        )
                                        .build()
                                gestureHint = "Quality: " +
                                    MediumLater.qualityLabel(
                                        format.width, format.height,
                                        format.bitrate,
                                        format.frameRate,
                                    )
                                showQualityDialog = false
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQualityDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }

    if (showSleepDialog) {
        PlayerSheet(
            onDismissRequest = { showSleepDialog = false },
            title = { Text("Sleep timer") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!isLive) {
                        SheetOption(
                            label = "End of this episode",
                            subtitle = "Pause when it finishes; " +
                                "no auto-next",
                            selected = sleepAtEpisodeEnd,
                            icon = Icons.Filled.Bedtime,
                        ) {
                            sleepAtEpisodeEnd = true
                            sleepEndsAt = 0
                            gestureHint = "Sleep at end of episode"
                            showSleepDialog = false
                        }
                    }
                    listOf(15, 30, 45, 60, 90).forEach { mins ->
                        SheetOption(
                            label = "$mins minutes",
                            icon = Icons.Filled.Bedtime,
                        ) {
                            sleepAtEpisodeEnd = false
                            sleepEndsAt = System.currentTimeMillis() + mins * 60_000L
                            gestureHint = "Sleep in ${mins}m"
                            showSleepDialog = false
                        }
                    }
                    if (sleepEndsAt > 0 || sleepAtEpisodeEnd) {
                        SheetOption(label = "Turn off timer") {
                            sleepEndsAt = 0
                            sleepAtEpisodeEnd = false
                            showSleepDialog = false
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSleepDialog = false }) { Text(stringResource(R.string.action_close)) }
            },
        )
    }

    if (showEqDialog) {
        val presets = remember {
            runCatching {
                val probe = android.media.audiofx.Equalizer(0, player.audioSessionId)
                val names = (0 until probe.numberOfPresets).map {
                    probe.getPresetName(it.toShort())
                }
                probe.release()
                names
            }.getOrDefault(emptyList())
        }
        PlayerSheet(
            onDismissRequest = { showEqDialog = false },
            title = { Text("Equalizer") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Sound preset, remembered for every title. " +
                            "Current: $eqPreset",
                        style = MaterialTheme.typography.bodySmall,
                        color = NovaColors.TextSecondary,
                    )
                    SheetOption(
                        label = "Off",
                        subtitle = "Original sound",
                        selected = eqPreset == "Off",
                        icon = Icons.Filled.GraphicEq,
                    ) {
                        runCatching { equalizer?.enabled = false }
                        eqPreset = "Off"
                        onPersistAudio("Off", dialogueBoost)
                        showEqDialog = false
                    }
                    SheetOption(
                        label = "Dialogue boost",
                        subtitle = "Louder, clearer voices " +
                            "(remembered)",
                        selected = dialogueBoost,
                        icon = Icons.Filled.VolumeUp,
                    ) {
                        dialogueBoost = !dialogueBoost
                        onPersistAudio(eqPreset, dialogueBoost)
                    }
                    if (presets.isEmpty()) {
                        Text(
                            "No equalizer presets on this device.",
                            color = NovaColors.TextSecondary,
                        )
                    }
                    presets.forEachIndexed { index, name ->
                        SheetOption(
                            label = name,
                            selected = eqPreset == name,
                            icon = Icons.Filled.GraphicEq,
                        ) {
                            runCatching {
                                if (equalizer == null) {
                                    equalizer = android.media.audiofx.Equalizer(
                                        0, player.audioSessionId,
                                    )
                                }
                                equalizer?.usePreset(index.toShort())
                                equalizer?.enabled = true
                                eqPreset = name
                                onPersistAudio(name, dialogueBoost)
                            }.onFailure {
                                gestureHint = "Equalizer unavailable"
                            }
                            showEqDialog = false
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showEqDialog = false }) { Text(stringResource(R.string.action_close)) }
            },
        )
    }
}


/** Glass bottom sheet used for every player menu. */
@OptIn(ExperimentalMaterial3Api::class)


/**
 * Premium selectable row for player sheets (v1.2.95): glass
 * surface, gradient check disc when selected. Replaces the
 * plain TextButton lists (aspect/speed/tracks/sleep/EQ...).
 */
@Composable
private fun SheetOption(
    label: String,
    selected: Boolean = false,
    subtitle: String = "",
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                if (selected) {
                    NovaColors.InkHighest
                } else {
                    NovaColors.InkCardSoft
                },
            )
            .border(
                1.dp,
                if (selected) {
                    NovaColors.Magenta.copy(alpha = 0.65f)
                } else {
                    NovaColors.glassBorderSoft
                },
                RoundedCornerShape(18.dp),
            )
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(
                    if (enabled) {
                        NovaColors.accentGradient
                    } else {
                        Brush.linearGradient(
                            listOf(
                                Color.Gray.copy(alpha = 0.45f),
                                Color.Gray.copy(alpha = 0.45f),
                            )
                        )
                    }
                ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    icon, contentDescription = null,
                    tint = if (enabled) {
                        Color.White
                    } else {
                        Color.White.copy(alpha = 0.55f)
                    },
                    modifier = Modifier.size(19.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                label,
                fontWeight = if (selected) {
                    FontWeight.ExtraBold
                } else {
                    FontWeight.SemiBold
                },
                // Disabled (unsupported track / busy) rows are
                // visibly grey, never full-strength.
                color = if (enabled) {
                    NovaColors.TextPrimary
                } else {
                    NovaColors.TextSecondary.copy(alpha = 0.55f)
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = NovaColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(NovaColors.accentGradient),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Check, contentDescription = "Selected",
                    tint = Color.White, modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

/** Label/value row for info sheets (stream info, diagnostics). */
@Composable
private fun SheetInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(NovaColors.InkCardSoft)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = NovaColors.TextSecondary,
            modifier = Modifier.weight(1f),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = NovaColors.TextPrimary,
        )
    }
}

/** Labelled glass group in the tidy More-options sheet. */
@Composable
private fun MoreGroup(
    label: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.ExtraBold,
            color = NovaColors.Cyan,
        )
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout
                .PaddingValues(horizontal = 8.dp, vertical = 6.dp),
        ) {
            Column { content() }
        }
    }
}

/** One fitted icon row: gradient icon disc, label, value right. */
@Composable
private fun MoreRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(NovaColors.accentGradient),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon, contentDescription = null,
                tint = Color.White, modifier = Modifier.size(19.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            label,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (value.isNotBlank()) {
            Text(
                value,
                style = MaterialTheme.typography.bodySmall,
                color = NovaColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Connected-TV controls shared by DLNA + Chromecast:
 *  a working seeker slider (drag/tap to jump anywhere on the
 *  TV, v1.2.97 — before it was a dead progress line), one
 *  fitted row of equal pills — −10s, play/pause, +10s —
 *  labels never wrap (the old +10s broke into "+1 / 0s"),
 *  styled volume, one Stop pill. */
@Composable
private fun CastControls(
    positionMs: Long,
    durationMs: Long,
    volume: Float,
    isPlaying: Boolean,
    seekBusy: Boolean,
    onVolume: (Float) -> Unit,
    onVolumeFinished: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeekTo: (Long) -> Unit = {},
    onStop: () -> Unit,
    // Series only: episode navigation on the TV.
    hasPrevEpisode: Boolean = false,
    hasNextEpisode: Boolean = false,
    onPrevEpisode: () -> Unit = {},
    onNextEpisode: () -> Unit = {},
    // Live TV only: channel switching on the TV.
    channelNames: List<String> = emptyList(),
    currentChannelIndex: Int = -1,
    onPrevChannel: () -> Unit = {},
    onNextChannel: () -> Unit = {},
    onSelectChannel: (Int) -> Unit = {},
) {
    var showChannelList by remember { mutableStateOf(false) }
    var castScrubbing by remember { mutableStateOf(false) }
    var castScrubFraction by remember { mutableFloatStateOf(0f) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (durationMs > 0L) {
            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                val fraction = (positionMs.toFloat() /
                    durationMs.toFloat()).coerceIn(0f, 1f)
                val shownMs = if (castScrubbing) {
                    (castScrubFraction * durationMs).toLong()
                } else positionMs
                Slider(
                    value = if (castScrubbing) {
                        castScrubFraction
                    } else fraction,
                    onValueChange = { value ->
                        castScrubbing = true
                        castScrubFraction = value
                    },
                    onValueChangeFinished = {
                        castScrubbing = false
                        onSeekTo(
                            (castScrubFraction * durationMs).toLong(),
                        )
                    },
                    valueRange = 0f..1f,
                    modifier = Modifier.fillMaxWidth(),
                    colors = SliderDefaults.colors(
                        thumbColor = NovaColors.Cyan,
                        activeTrackColor = NovaColors.Magenta,
                        inactiveTrackColor = NovaColors.InkCardSoft,
                    ),
                )
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        Dlna.formatSeekTime(shownMs),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = NovaColors.Cyan,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        Dlna.formatSeekTime(durationMs),
                        style = MaterialTheme.typography.bodySmall,
                        color = NovaColors.TextSecondary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CastPillButton(
                label = "-10s",
                icon = Icons.Filled.Replay10,
                modifier = Modifier.weight(1f),
                enabled = true,
            ) { onSeekBy(-10_000L) }
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(CircleShape)
                    .background(NovaColors.accentGradient)
                    .clickable { onTogglePlayPause() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (isPlaying) {
                        Icons.Filled.Pause
                    } else {
                        Icons.Filled.PlayArrow
                    },
                    contentDescription = if (isPlaying) {
                        "Pause on TV"
                    } else {
                        "Play on TV"
                    },
                    tint = Color.White,
                    modifier = Modifier.size(30.dp),
                )
            }
            CastPillButton(
                label = "+10s",
                icon = Icons.Filled.Forward10,
                modifier = Modifier.weight(1f),
                enabled = true,
            ) { onSeekBy(10_000L) }
        }
        if (seekBusy) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = NovaColors.Cyan,
                )
                Text(
                    "Seeking on TV…",
                    style = MaterialTheme.typography.bodySmall,
                    color = NovaColors.TextSecondary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        if (hasPrevEpisode || hasNextEpisode) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CastPillButton(
                    label = "Prev ep",
                    icon = Icons.Filled.SkipPrevious,
                    modifier = Modifier.weight(1f),
                    enabled = hasPrevEpisode,
                ) { onPrevEpisode() }
                CastPillButton(
                    label = "Next ep",
                    icon = Icons.Filled.SkipNext,
                    modifier = Modifier.weight(1f),
                    enabled = hasNextEpisode,
                ) { onNextEpisode() }
            }
        }
        if (channelNames.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CastPillButton(
                    label = "Prev ch",
                    icon = Icons.Filled.KeyboardArrowDown,
                    modifier = Modifier.weight(1f),
                    enabled = true,
                ) { onPrevChannel() }
                CastPillButton(
                    label = if (showChannelList) {
                        "Hide list"
                    } else {
                        "Channels"
                    },
                    icon = Icons.Filled.List,
                    modifier = Modifier.weight(1f),
                    enabled = true,
                ) { showChannelList = !showChannelList }
                CastPillButton(
                    label = "Next ch",
                    icon = Icons.Filled.KeyboardArrowUp,
                    modifier = Modifier.weight(1f),
                    enabled = true,
                ) { onNextChannel() }
            }
            if (showChannelList) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 240.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(NovaColors.InkCardSoft)
                        .border(
                            1.dp,
                            NovaColors.Violet.copy(alpha = 0.45f),
                            RoundedCornerShape(18.dp),
                        )
                        .verticalScroll(rememberScrollState())
                        .padding(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    channelNames.forEachIndexed { index, name ->
                        val current = index == currentChannelIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (current) {
                                        NovaColors.accentGradient
                                    } else {
                                        Brush.linearGradient(
                                            listOf(
                                                Color.Transparent,
                                                Color.Transparent,
                                            ),
                                        )
                                    },
                                )
                                .clickable(enabled = !current) {
                                    showChannelList = false
                                    onSelectChannel(index)
                                }
                                .padding(
                                    horizontal = 12.dp,
                                    vertical = 10.dp,
                                ),
                            verticalAlignment =
                                Alignment.CenterVertically,
                        ) {
                            Text(
                                "${index + 1}",
                                style = MaterialTheme.typography
                                    .bodySmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (current) {
                                    Color.White
                                } else {
                                    NovaColors.Cyan
                                },
                                maxLines = 1,
                                softWrap = false,
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                name,
                                fontWeight = if (current) {
                                    FontWeight.ExtraBold
                                } else {
                                    FontWeight.SemiBold
                                },
                                color = if (current) {
                                    Color.White
                                } else {
                                    NovaColors.TextPrimary
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (current) {
                                Text(
                                    "On TV",
                                    style = MaterialTheme.typography
                                        .bodySmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.VolumeUp,
                contentDescription = "TV volume",
                tint = NovaColors.TextSecondary,
                modifier = Modifier.size(18.dp),
            )
            Slider(
                value = volume.coerceIn(0f, 1f),
                onValueChange = onVolume,
                onValueChangeFinished = onVolumeFinished,
                valueRange = 0f..1f,
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(
                    thumbColor = NovaColors.Cyan,
                    activeTrackColor = NovaColors.Violet,
                    inactiveTrackColor = NovaColors.InkCardSoft,
                ),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(50))
                .background(NovaColors.InkCardSoft)
                .border(
                    1.dp,
                    NovaColors.Magenta.copy(alpha = 0.6f),
                    RoundedCornerShape(50),
                )
                .clickable { onStop() }
                .padding(vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "Stop · resume on phone",
                fontWeight = FontWeight.Bold,
                color = NovaColors.TextPrimary,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun CastPillButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .height(52.dp)
            .clip(RoundedCornerShape(50))
            .background(NovaColors.InkCardSoft)
            .border(
                1.dp,
                NovaColors.Violet.copy(alpha = 0.55f),
                RoundedCornerShape(50),
            )
            .clickable(enabled = enabled) { onClick() },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (enabled) {
                NovaColors.Cyan
            } else {
                NovaColors.TextSecondary.copy(alpha = 0.4f)
            },
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            fontWeight = FontWeight.ExtraBold,
            color = if (enabled) {
                NovaColors.TextPrimary
            } else {
                NovaColors.TextSecondary.copy(alpha = 0.4f)
            },
            maxLines = 1,
            softWrap = false,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerSheet(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // Premium Nebula sheet (v1.2.95): opaque ink surface,
        // rounded top, gradient drag handle — every player menu
        // shares this instead of plain Material grey.
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = NovaColors.InkRaised,
        contentColor = NovaColors.TextPrimary,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 2.dp)
                    .size(width = 44.dp, height = 5.dp)
                    .clip(RoundedCornerShape(50))
                    .background(NovaColors.accentGradient),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .popEntrance(50L)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp, vertical = 10.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Box {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.material3.LocalContentColor provides NovaColors.TextPrimary,
                    androidx.compose.material3.LocalTextStyle provides
                        MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            color = NovaColors.TextPrimary,
                        ),
                ) { title() }
            }
            Spacer(Modifier.height(10.dp))
            text()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) { confirmButton() }
            Spacer(Modifier.height(10.dp))
        }
    }
}

/**
 * Hero seek bar: thick gradient track with glow, buffered portion,
 * large white-core thumb that springs up while scrubbing, drag anywhere,
 * tap to seek with ripple, time-preview bubble, haptics, seek on release.
 * Position ticks arrive ~4/sec; fill animates smoothly between them.
 */
@Composable
private fun NovaSeekBar(
    compact: Boolean = false,
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    scrubbing: Boolean,
    scrubValue: Float,
    onScrubStart: (Float) -> Unit,
    onScrub: (Float) -> Unit,
    onScrubEnd: () -> Unit,
    onTapSeek: (Float) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val playedFraction = CatalogQuery.seekFraction(positionMs, durationMs)
    val bufferedFraction = CatalogQuery.seekFraction(bufferedMs, durationMs)
    val animatedFraction by animateFloatAsState(
        targetValue = playedFraction,
        animationSpec = tween(durationMillis = 240),
        label = "seekFill",
    )
    val displayFraction = if (scrubbing) scrubValue else animatedFraction
    val thumbScale by animateFloatAsState(
        targetValue = if (scrubbing) 1.35f else 1f,
        animationSpec = AnimationPrefs.springSpec(),
        label = "seekThumb",
    )
    var rippleFraction by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(rippleFraction) {
        if (rippleFraction != null) {
            delay(420)
            rippleFraction = null
        }
    }
    val tabular = TextStyle(fontFeatureSettings = "tnum")
    Column {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (compact) 38.dp else 52.dp)
                .pointerInput(durationMs) {
                    detectTapGestures { offset ->
                        val fraction = (offset.x / size.width.toFloat())
                            .coerceIn(0f, 1f)
                        rippleFraction = fraction
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onTapSeek(fraction)
                    }
                }
                .pointerInput(durationMs) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onScrubStart(
                                (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                            )
                        },
                        onDragEnd = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onScrubEnd()
                        },
                        onDragCancel = { onScrubEnd() },
                    ) { change, _ ->
                        change.consume()
                        onScrub(
                            (change.position.x / size.width.toFloat())
                                .coerceIn(0f, 1f)
                        )
                    }
                },
        ) {
            val trackWidth = maxWidth
            // Time-preview bubble above the thumb while scrubbing.
            if (scrubbing) {
                val previewMs = (scrubValue * durationMs).toLong()
                val bubbleX = (trackWidth * scrubValue - 62.dp)
                    .coerceIn(0.dp, (trackWidth - 124.dp).coerceAtLeast(0.dp))
                Box(
                    modifier = Modifier
                        .offset { IntOffset(bubbleX.roundToPx(), 0) }
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .border(
                            1.dp, Color.White.copy(alpha = 0.25f),
                            RoundedCornerShape(50),
                        )
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                ) {
                    Text(
                        "${formatTime(previewMs)} / -${formatTime(durationMs - previewMs)}",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        style = tabular,
                        maxLines = 1,
                    )
                }
            }
            // Track
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(bottom = 13.dp)
                    .height(if (scrubbing) 12.dp else 9.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.18f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(bufferedFraction)
                        .height(12.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.38f)),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(displayFraction.coerceIn(0f, 1f))
                        .height(12.dp)
                        .shadow(
                            12.dp, RoundedCornerShape(50), clip = false,
                            ambientColor = NovaColors.Magenta,
                            spotColor = NovaColors.Magenta,
                        )
                        .clip(RoundedCornerShape(50))
                        .background(NovaColors.accentGradient),
                )
            }
            // Tap ripple
            rippleFraction?.let { fraction ->
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                (trackWidth * fraction - 22.dp).roundToPx(),
                                8.dp.roundToPx(),
                            )
                        }
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.22f))
                        .border(1.dp, Color.White.copy(alpha = 0.5f), CircleShape),
                )
            }
            // Thumb: white core + gradient ring, springs up while scrubbing.
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .offset {
                        IntOffset(
                            (trackWidth * displayFraction - 14.dp).roundToPx(),
                            (-4).dp.roundToPx(),
                        )
                    }
                    .size(28.dp)
                    .scale(thumbScale)
                    .shadow(
                        14.dp, CircleShape, clip = false,
                        ambientColor = NovaColors.Magenta,
                        spotColor = NovaColors.Magenta,
                    )
                    .clip(CircleShape)
                    .background(NovaColors.accentGradientDiagonal)
                    .border(2.dp, Color.White.copy(alpha = 0.85f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(Color.White),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val shownMs = if (scrubbing) (scrubValue * durationMs).toLong() else positionMs
            Text(
                formatTime(shownMs),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                style = tabular,
            )
            Text(
                "-${formatTime((durationMs - shownMs).coerceAtLeast(0))}  ·  " +
                    formatTime(durationMs),
                color = Color.White.copy(alpha = 0.82f),
                style = tabular,
            )
        }
    }
}

/** Live-edge indicator: EPG programme progress when available. */
@Composable
private fun LiveEdgeBar(nowProgram: EpgProgram?, nowSec: Long) {
    val fraction = if (nowProgram != null) {
        CatalogQuery.liveProgramFraction(nowSec, nowProgram.start, nowProgram.end)
    } else 1f
    val animated by animateFloatAsState(
        targetValue = fraction,
        animationSpec = tween(durationMillis = 400),
        label = "liveEdge",
    )
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LiveBadge()
            Text(
                nowProgram?.title ?: "Live edge",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (nowProgram != null) {
                val fmt = remember {
                    java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                }
                Text(
                    "${fmt.format(java.util.Date(nowProgram.start * 1000))} – " +
                        fmt.format(java.util.Date(nowProgram.end * 1000)),
                    color = Color.White.copy(alpha = 0.82f),
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(9.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.White.copy(alpha = 0.18f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animated.coerceIn(0f, 1f))
                    .height(9.dp)
                    .shadow(
                        10.dp, RoundedCornerShape(50), clip = false,
                        ambientColor = NovaColors.LiveRed,
                        spotColor = NovaColors.LiveRed,
                    )
                    .clip(RoundedCornerShape(50))
                    .background(
                        Brush.horizontalGradient(
                            listOf(NovaColors.LiveRed, NovaColors.Magenta)
                        )
                    ),
            )
        }
    }
}


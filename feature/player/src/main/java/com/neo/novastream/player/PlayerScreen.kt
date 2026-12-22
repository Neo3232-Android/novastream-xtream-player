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
import com.neo.novastream.ui.R
import androidx.compose.ui.res.stringResource
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.Diagnostics
import com.neo.novastream.data.NetworkMonitor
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
 * Audit C player policies (pure + unit-tested): adaptive Auto
 * cap under Data saver, live-drawer preconnect targets,
 * subtitle provider fallback/ranking, scrub-thumbnail policy.
 * No automatic quality/version picking anywhere here: the cap
 * only bounds the adaptive (Auto) ladder on metered data, a
 * manual quality override remains the user's choice.
 */
object PlayerAuditC {

    /** Data-saver adaptive ceiling: ~480p-class bitrate. */
    const val DATA_SAVER_MAX_BITRATE: Int = 1_500_000

    /**
     * Max adaptive video bitrate, or [Int.MAX_VALUE] for no
     * cap. Mirrors NetworkGate semantics: Data saver only
     * bites on a connected metered network, so Wi-Fi playback
     * is never silently degraded.
     */
    fun adaptiveCapBitrate(
        dataSaver: Boolean,
        connected: Boolean,
        metered: Boolean,
    ): Int = if (dataSaver && connected && metered) {
        DATA_SAVER_MAX_BITRATE
    } else {
        Int.MAX_VALUE
    }

    /**
     * Origins worth preconnecting when the live drawer opens:
     * the backup server first (zap/failover target), then
     * distinct M3U channel origins, capped. Preconnect is
     * DNS/TCP/TLS only (PlaybackNet HEAD "/") — never a stream
     * fetch, so the max-1 slot and the current channel are
     * untouched. The current origin is already connected and
     * excluded. Credential paths never leave the device:
     * origins carry no path/query.
     */
    fun drawerPreconnectOrigins(
        currentUrl: String,
        fallbackUrl: String,
        channelUrls: List<String>,
        cap: Int = 4,
    ): List<String> {
        val current = PlaybackTuning.originOf(currentUrl)
        val origins = LinkedHashSet<String>()
        // Exclude the current origin BEFORE the cap: removing
        // it after filling to cap wasted a preconnect slot
        // (and a fallback on the current origin must not
        // re-add it).
        fun add(url: String) {
            val origin = PlaybackTuning.originOf(url) ?: return
            if (origin != current) origins += origin
        }
        add(fallbackUrl)
        for (url in channelUrls) {
            if (origins.size >= cap) break
            add(url)
        }
        return origins.take(cap)
    }

    private val qualityTokens = listOf(
        "2160p", "1080p", "720p", "480p", "4k",
    )
    private val sourceTokens = listOf(
        "web-dl", "webrip", "bluray", "blu-ray", "hdtv", "hdrip",
    )

    /**
     * Rank subtitle results for THIS stream: exact episode
     * token wins, a wrong-episode release is buried, quality/
     * source tokens matching the stream hint help, hearing-
     * impaired/AI and ASS (styling stripped in overlay) rank
     * below plain SRT/VTT. Duplicates (same download URL, or
     * same release+language+format — the provider's hash-less
     * duplicates) collapse to the first occurrence. A true
     * file-hash match is impossible here: hashing needs the
     * video bytes, and fetching them would spend the max-1
     * connection.
     */
    fun rankSubtitles(
        results: List<SubtitleSearch.Result>,
        season: Int?,
        episode: Int?,
        streamHint: String,
    ): List<SubtitleSearch.Result> {
        val hint = streamHint.lowercase()
        val seen = HashSet<String>()
        val deduped = results.filter { result ->
            val key = result.downloadUrl.ifBlank {
                result.releaseName.lowercase() + "|" +
                    result.language + "|" + result.format
            }
            seen.add(key)
        }
        fun score(result: SubtitleSearch.Result): Int {
            val release = result.releaseName.lowercase()
            var value = 0
            // Provider-verified exact file-hash match beats
            // every heuristic below.
            if (result.hashMatch) value += 100
            if (season != null && episode != null) {
                val exact = "s" +
                    season.toString().padStart(2, '0') + "e" +
                    episode.toString().padStart(2, '0')
                val anyEpisode = Regex("s\\d{1,2}e\\d{1,3}")
                value += when {
                    exact in release -> 40
                    anyEpisode.containsMatchIn(release) -> -40
                    else -> 0
                }
            }
            for (token in qualityTokens) {
                if (token in release && token in hint) value += 15
            }
            for (token in sourceTokens) {
                if (token in release && token in hint) value += 10
            }
            value += when (result.format.lowercase()) {
                "srt" -> 10
                "vtt" -> 8
                "ass", "ssa" -> 4
                else -> 0
            }
            if (result.hearingImpaired) value -= 30
            if (result.aiGenerated) value -= 20
            if (result.bytes in 10_000L..2_000_000L) value += 5
            return value
        }
        return deduped.sortedByDescending { score(it) }
    }

    enum class SubtitleDelayRoute {
        /** Embedded track (incl. ASS/PGS bitmap cues) shifted
         *  by DelayedTextRenderer. */
        EMBEDDED_RENDERER,

        /** External file cues shifted at overlay lookup. */
        OVERLAY,

        /** No delay path (external PGS bitmap file). */
        NONE,
    }

    /**
     * Where subtitle delay applies. Embedded ASS and PGS both
     * reach the text renderer as timed cues, so the delay
     * renderer shifts them; external ASS/SRT/VTT shift at
     * overlay cue lookup; an external PGS file has no cue
     * text to shift and is not a supported external format.
     */
    fun subtitleDelayRoute(
        external: Boolean,
        format: String,
    ): SubtitleDelayRoute {
        val clean = format.lowercase().trim()
            .removePrefix(".")
        return when {
            !external -> SubtitleDelayRoute.EMBEDDED_RENDERER
            clean in setOf("srt", "vtt", "ass", "ssa") ->
                SubtitleDelayRoute.OVERLAY
            else -> SubtitleDelayRoute.NONE
        }
    }

    /**
     * Scrub-thumbnail policy. Remote streams are NEVER
     * thumbnailed by extraction: a second connection for
     * frames would spend the max-1 slot (and hand the
     * credential URL to a retriever). Only local downloads
     * may be extracted, in bounded time buckets so a long
     * movie cannot cache unbounded bitmaps.
     */
    fun scrubThumbnailsAllowed(url: String): Boolean =
        url.startsWith("file:") || url.startsWith("content:")

    /** Bucket start for [positionMs]; bucket size grows so
     *  at most ~240 thumbnails span the title. */
    fun scrubThumbnailBucketMs(
        positionMs: Long,
        durationMs: Long,
    ): Long {
        if (durationMs <= 0L) return 0L
        val bucketSize = maxOf(5_000L, durationMs / 240L)
        return (positionMs.coerceIn(0L, durationMs) /
            bucketSize) * bucketSize
    }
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
    onNextEpisodeRequest: () -> PlayRequest? = { null },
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
    val subtitleDelayMsState = remember(request.url) {
        mutableLongStateOf(
            PlaybackRecovery.clampSubtitleDelay(session.subtitleDelayMs)
        )
    }
    var subtitleDelayMs by subtitleDelayMsState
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
    val useDelayProcessorState = remember(request.url) {
        mutableStateOf(delayPrefsEarly.getLong(delayKeyEarly, 0L) != 0L)
    }
    var useDelayProcessor by useDelayProcessorState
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
    val rebuildResumeMsState = remember(request.url) { mutableLongStateOf(-1L) }
    var rebuildResumeMs by rebuildResumeMsState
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

    val isPlayingState = remember { mutableStateOf(false) }
    var isPlaying by isPlayingState
    val isBufferingState = remember { mutableStateOf(true) }
    var isBuffering by isBufferingState
    val errorTextState = remember { mutableStateOf<String?>(null) }
    var errorText by errorTextState
    val positionMsState = remember { mutableLongStateOf(0L) }
    var positionMs by positionMsState
    val durationMsState = remember { mutableLongStateOf(0L) }
    var durationMs by durationMsState
    val showControlsState = remember { mutableStateOf(true) }
    var showControls by showControlsState
    // v1.2.102: when controls last appeared. The center play/pause
    // button sits exactly where a tap-to-show/hide-controls lands,
    // and AnimatedVisibility keeps it hit-testable while fading
    // out — so a middle tap meant to toggle controls randomly
    // paused playback. Transport clicks are ignored for a short
    // window after controls appear and whenever they are hiding.
    val controlsShownAtMsState = remember { mutableLongStateOf(0L) }
    var controlsShownAtMs by controlsShownAtMsState
    fun transportClickAllowed(): Boolean =
        showControls &&
            android.os.SystemClock.uptimeMillis() - controlsShownAtMs > 450L
    val lockedState = remember { mutableStateOf(false) }
    var locked by lockedState
    val inPipState = remember { mutableStateOf(false) }
    var inPip by inPipState
    val resizeModeState = remember { mutableIntStateOf(session.resizeMode) }
    var resizeMode by resizeModeState
    // Held so Screenshot can capture the video surface alone (v1.2.99).
    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }
    val speedState = remember { mutableFloatStateOf(session.speed) }
    var speed by speedState
    val showSpeedDialogState = remember { mutableStateOf(false) }
    var showSpeedDialog by showSpeedDialogState
    val showAudioDialogState = remember { mutableStateOf(false) }
    var showAudioDialog by showAudioDialogState
    val showSubtitleDialogState = remember { mutableStateOf(false) }
    var showSubtitleDialog by showSubtitleDialogState
    val showInfoDialogState = remember { mutableStateOf(false) }
    var showInfoDialog by showInfoDialogState
    val tracksState = remember { mutableStateOf<Tracks?>(null) }
    var tracks by tracksState
    val gestureHintState = remember { mutableStateOf<String?>(null) }
    var gestureHint by gestureHintState
    // Swipe brightness/volume indicator (v1.2.10): dedicated state so
    // drag events never restart a hint timer or flicker a center pill.
    val swipeKindState = remember { mutableStateOf<String?>(null) } // "brightness"|"volume"
    var swipeKind by swipeKindState
    val swipeFractionState = remember { mutableFloatStateOf(0f) }
    var swipeFraction by swipeFractionState
    val swipeActiveState = remember { mutableStateOf(false) }
    var swipeActive by swipeActiveState
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val showMoreDialogState = remember { mutableStateOf(false) }
    var showMoreDialog by showMoreDialogState
    val showKeypadState = remember { mutableStateOf(false) }
    var showKeypad by showKeypadState
    val showSleepDialogState = remember { mutableStateOf(false) }
    var showSleepDialog by showSleepDialogState
    val showEqDialogState = remember { mutableStateOf(false) }
    var showEqDialog by showEqDialogState
    val sleepEndsAtState = remember { mutableLongStateOf(0L) }
    var sleepEndsAt by sleepEndsAtState
    val statsOnState = remember { mutableStateOf(settings.statsOverlay) }
    var statsOn by statsOnState
    val autoNextCountdownState = remember { mutableIntStateOf(-1) }
    var autoNextCountdown by autoNextCountdownState
    val eqPresetState = remember { mutableStateOf(settings.eqPreset) }
    var eqPreset by eqPresetState
    val dialogueBoostState = remember {
        mutableStateOf(settings.dialogueBoost)
    }
    var dialogueBoost by dialogueBoostState
    var loudness by remember {
        mutableStateOf<android.media.audiofx.LoudnessEnhancer?>(null)
    }
    val sleepAtEpisodeEndState = remember { mutableStateOf(false) }
    var sleepAtEpisodeEnd by sleepAtEpisodeEndState
    val showQualityDialogState = remember { mutableStateOf(false) }
    var showQualityDialog by showQualityDialogState
    val pinchZoomState = remember { mutableFloatStateOf(1f) }
    var pinchZoom by pinchZoomState
    val pinchPanXState = remember { mutableFloatStateOf(0f) }
    var pinchPanX by pinchPanXState
    val pinchPanYState = remember { mutableFloatStateOf(0f) }
    var pinchPanY by pinchPanYState
    val sleepAtEndState = rememberUpdatedState(sleepAtEpisodeEnd)
    val equalizerState = remember { mutableStateOf<android.media.audiofx.Equalizer?>(null) }
    var equalizer by equalizerState
    val scrubbingState = remember { mutableStateOf(false) }
    var scrubbing by scrubbingState
    val scrubValueState = remember { mutableFloatStateOf(0f) }
    var scrubValue by scrubValueState
    val bufferedMsState = remember { mutableLongStateOf(0L) }
    var bufferedMs by bufferedMsState
    val playbackEndedState = remember { mutableStateOf(false) }
    var playbackEnded by playbackEndedState
    // Aspect-ratio toast (tap cycles Fit/Fill/Zoom, no list).
    val aspectToastState = remember {
        mutableStateOf<Pair<String, String>?>(null)
    }
    var aspectToast by aspectToastState
    // v1.2.63 batch state
    val playerScope = rememberCoroutineScope()
    val delayPrefs = remember {
        context.getSharedPreferences("player_sync", android.content.Context.MODE_PRIVATE)
    }
    val delayKey = "audio_delay_" + request.type + "_" +
        request.itemId.ifBlank { request.title }
    val audioDelayMsState = remember(request.url) {
        mutableLongStateOf(delayPrefs.getLong(delayKey, 0L))
    }
    var audioDelayMs by audioDelayMsState
    // Synchronous per-title delay write: host-scoped processor/
    // holder must hold THIS title's values before any effect
    // prepares/flushes the reused player.
    audioDelayProcessor.delayMs = audioDelayMs
    subtitleDelayHolder.delayMs = subtitleDelayMs
    val showAudioDelayDialogState = remember { mutableStateOf(false) }
    var showAudioDelayDialog by showAudioDelayDialogState
    val subtitleSizeSpState = remember {
        mutableIntStateOf(
            if (session.subtitleSizeSp > 0) session.subtitleSizeSp
            else settings.subtitleSizeSp
        )
    }
    var subtitleSizeSp by subtitleSizeSpState
    // Subtitle look, editable in-player with a live preview
    // (v1.2.156). Local state drives the overlay + embedded
    // CaptionStyle instantly; every change persists to settings
    // (per-viewer) so Settings and the next title match.
    val subtitleColorNameState = remember {
        mutableStateOf(settings.subtitleColor)
    }
    var subtitleColorName by subtitleColorNameState
    val subtitleBackgroundOnState = remember {
        mutableStateOf(settings.subtitleBackground)
    }
    var subtitleBackgroundOn by subtitleBackgroundOnState
    val subtitleBoldOnState = remember {
        mutableStateOf(settings.subtitleBold)
    }
    var subtitleBoldOn by subtitleBoldOnState
    val subtitleOutlineOnState = remember {
        mutableStateOf(settings.subtitleOutline)
    }
    var subtitleOutlineOn by subtitleOutlineOnState
    fun persistSubtitleStyle() {
        onPersistSubtitleStyle(
            subtitleSizeSp, subtitleColorName, subtitleBackgroundOn,
            subtitleBoldOn, subtitleOutlineOn,
        )
    }
    val showSubtitleSearchState = remember { mutableStateOf(false) }
    var showSubtitleSearch by showSubtitleSearchState
    val subtitleLanguageState = remember {
        mutableStateOf(
            PlayerSession.effectiveSubtitleLanguage(session.subtitleLanguage, settings.preferredSubtitleLanguage)
        )
    }
    var subtitleLanguage by subtitleLanguageState
    val subtitleResultsState = remember {
        mutableStateOf<List<SubtitleSearch.Result>>(emptyList())
    }
    var subtitleResults by subtitleResultsState
    val subtitleStatusState = remember { mutableStateOf("") }
    var subtitleStatus by subtitleStatusState
    val subtitleBusyState = remember { mutableStateOf(false) }
    var subtitleBusy by subtitleBusyState
    val showWatchTogetherState = remember {
        mutableStateOf(request.openWatchTogether)
    }
    var showWatchTogether by showWatchTogetherState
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
    val activePlaybackUrlState = remember(request.url) {
        val remembered = PlaybackRecovery.rememberedFormat(
            formatPrefs.getString("channel_formats", "").orEmpty(),
            channelFormatKey,
        )
        mutableStateOf(
            if (channelFormatKey.isNotBlank() && request.fallbackUrl.isNotBlank() &&
                PlaybackIntelligence.prefersBackup(formatPrefs.getString("channel_servers", "").orEmpty(), channelFormatKey)
            ) {
                request.fallbackUrl
            } else if (remembered != null) {
                PlaybackRecovery.withLiveFormat(request.url, remembered)
            } else {
                request.url
            }
        )
    }
    var activePlaybackUrl by activePlaybackUrlState
    // Bounded recovery incident state; resets after 30s of
    // stable playing or on manual Retry. Never loops forever.
    val recoveryAttemptState = remember(request.url) { mutableIntStateOf(0) }
    var recoveryAttempt by recoveryAttemptState
    // Alternate copies of this title for recovery only: other
    // versions (from the request) interleaved with this copy's
    // container swap. Computed once per title; healthy playback
    // and instant seek/play never read it. Live keeps its own
    // HLS/TS flip and gets no alternates.
    val alternateTargets = remember(request.url) {
        if (request.type == ContentType.LIVE || request.isCatchup) {
            emptyList()
        } else {
            PlaybackRecovery.alternateTargets(
                request.url, request.fallbackUrl, request.alternateUrls,
            )
        }
    }
    // Alternates already attempted for this title: a copy that
    // failed once is not retried again this session, even when
    // a later incident (or manual Retry) earns a fresh budget.
    val triedAlternateUrls = remember(request.url) {
        mutableSetOf<String>()
    }
    // Latched at each incident's first attempt so the step list
    // cannot change shape mid-incident (see PlaybackRecovery).
    var recoverySkipRetrySame by remember(request.url) {
        mutableStateOf(false)
    }
    var hasPlayedThisTitle by remember(request.url) { mutableStateOf(false) }
    var loadStartedAtMs by remember(request.url) { mutableStateOf(System.currentTimeMillis()) }
    var liveEdgeSeekTried by remember(request.url) { mutableStateOf(false) }
    // Local playback deliberately stopped for a download /
    // external-player handoff (max-1 connection). Play resumes.
    val localStoppedForHandoffState = remember(request.url) {
        mutableStateOf(false)
    }
    var localStoppedForHandoff by localStoppedForHandoffState
    val handoffResumeMsState = remember(request.url) { mutableLongStateOf(0L) }
    var handoffResumeMs by handoffResumeMsState
    // Stats v2 counters (only written while stats/info visible).
    val droppedFramesTotalState = remember(request.url) { mutableIntStateOf(0) }
    var droppedFramesTotal by droppedFramesTotalState
    val bandwidthKbpsState = remember(request.url) { mutableIntStateOf(0) }
    var bandwidthKbps by bandwidthKbpsState
    // Applied external/online subtitle, kept across recovery
    // reloads and player rebuilds (audio/subtitle delay).
    val appliedSubtitleUriState = remember(request.url) { mutableStateOf("") }
    var appliedSubtitleUri by appliedSubtitleUriState
    var appliedSubtitleMime by remember(request.url) { mutableStateOf("") }
    var appliedSubtitleLanguage by remember(request.url) {
        mutableStateOf("")
    }
    // What the selector shows for the applied external subtitle.
    // Searched/local subtitles are overlay cues, not ExoPlayer
    // tracks, so without this row the chosen subtitle vanished
    // from the selector the moment it was picked (v1.2.156).
    val appliedSubtitleLabelState = remember(request.url) {
        mutableStateOf("")
    }
    var appliedSubtitleLabel by appliedSubtitleLabelState
    val appliedSubtitleSourceState = remember(request.url) {
        mutableStateOf("")
    }
    var appliedSubtitleSource by appliedSubtitleSourceState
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
    val externalCueTextState = remember(request.url) {
        mutableStateOf("")
    }
    var externalCueText by externalCueTextState
    // Retained-but-inactive external subtitle: switching to Off or
    // an embedded track keeps the downloaded subtitle in the
    // selector (unselected); tapping it reactivates instantly
    // from retained cues — no re-download, no stream reload.
    val externalActiveState = remember(request.url) {
        mutableStateOf(false)
    }
    var externalActive by externalActiveState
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
    val castActiveState = remember(request.url) { mutableStateOf(false) }
    var castActive by castActiveState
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
    val castTokenState = remember(request.url) {
        mutableStateOf<CastGate.Token?>(null)
    }
    var castToken by castTokenState
    val castTitleMismatchState = remember(request.url) {
        mutableStateOf(false)
    }
    var castTitleMismatch by castTitleMismatchState
    val dlnaTitleMismatchState = remember(request.url) {
        mutableStateOf(false)
    }
    var dlnaTitleMismatch by dlnaTitleMismatchState
    val showCastDialogState = remember { mutableStateOf(false) }
    var showCastDialog by showCastDialogState
    val castStatusState = remember { mutableStateOf("") }
    var castStatus by castStatusState
    val castVolumeState = remember { mutableFloatStateOf(0.5f) }
    var castVolume by castVolumeState
    val castPlayingState = remember { mutableStateOf(true) }
    var castPlaying by castPlayingState
    val dlnaDevicesState = remember { mutableStateOf<List<Dlna.Device>>(emptyList()) }
    var dlnaDevices by dlnaDevicesState
    val dlnaDeviceState = remember { mutableStateOf<Dlna.Device?>(null) }
    var dlnaDevice by dlnaDeviceState
    // Last polled TV position/duration while DLNA casting: the
    // local player is paused at the pre-cast spot, so Continue
    // Watching must persist the TV's progress (audit v1.2.83 —
    // the 5s ticker kept re-saving the paused local position and
    // no DLNA progress was ever recorded).
    val dlnaPositionMsState = remember { mutableLongStateOf(0L) }
    var dlnaPositionMs by dlnaPositionMsState
    val dlnaDurationMsState = remember { mutableLongStateOf(0L) }
    var dlnaDurationMs by dlnaDurationMsState
    // Play/pause intent of the outgoing player, for rebuilds.
    var lastPlayWhenReady by remember(request.url) {
        mutableStateOf<Boolean?>(null)
    }
    val dlnaStatusState = remember { mutableStateOf("") }
    var dlnaStatus by dlnaStatusState
    val dlnaDiagnosticsState = remember { mutableStateOf("") }
    var dlnaDiagnostics by dlnaDiagnosticsState
    val dlnaBusyState = remember { mutableStateOf(false) }
    var dlnaBusy by dlnaBusyState
    val dlnaVolumeState = remember { mutableFloatStateOf(30f) }
    var dlnaVolume by dlnaVolumeState
    val dlnaPlayingState = remember { mutableStateOf(true) }
    var dlnaPlaying by dlnaPlayingState
    val dlnaSeekBusyState = remember { mutableStateOf(false) }
    var dlnaSeekBusy by dlnaSeekBusyState
    var dlnaSeekTargetMs by remember { mutableLongStateOf(-1L) }
    val showDlnaDiagnosticsState = remember { mutableStateOf(false) }
    var showDlnaDiagnostics by showDlnaDiagnosticsState
    val lastSubtitleUrlState = remember { mutableStateOf("") }
    var lastSubtitleUrl by lastSubtitleUrlState
    val lastSubtitleLanguageState = remember {
        mutableStateOf(session.subtitleLanguage)
    }
    var lastSubtitleLanguage by lastSubtitleLanguageState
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

    // Audit C adaptive Auto cap: Data saver bounds the
    // adaptive ladder on metered data only. Bitrate cap (not
    // size) so the quality sheet's Auto tap, which clears max
    // size, cannot silently drop the data-saver ceiling; a
    // manual quality override stays the user's explicit pick.
    val dataSaverState = rememberUpdatedState(settings.dataSaver)
    fun applyAdaptiveCap() {
        val net = NetworkMonitor.current(context)
        val cap = PlayerAuditC.adaptiveCapBitrate(
            dataSaver = dataSaverState.value,
            connected = net.connected,
            metered = net.metered,
        )
        runCatching {
            if (player.trackSelectionParameters
                    .maxVideoBitrate != cap
            ) {
                player.trackSelectionParameters =
                    player.trackSelectionParameters.buildUpon()
                        .setMaxVideoBitrate(cap)
                        .build()
            }
        }
    }
    LaunchedEffect(settings.dataSaver, player) {
        applyAdaptiveCap()
    }

    val epgProgramsState = remember(request.itemId) {
        mutableStateOf<List<EpgProgram>>(emptyList())
    }
    var epgPrograms by epgProgramsState
    // ---- Batch B: channel drawer + catch-up browser ----
    val showChannelDrawerState = remember { mutableStateOf(false) }
    var showChannelDrawer by showChannelDrawerState
    val catchupChannelState = remember { mutableStateOf<StreamItem?>(null) }
    var catchupChannel by catchupChannelState
    val catchupProgramsState = remember {
        mutableStateOf<List<EpgProgram>?>(null)
    }
    var catchupPrograms by catchupProgramsState
    // Audit C live-drawer preconnect (never prebuffer): warm
    // DNS/TCP/TLS to the backup/M3U origins while the drawer
    // is open so a zap skips the handshake. No stream fetch,
    // no credential path, max-1 slot untouched.
    LaunchedEffect(showChannelDrawer) {
        if (showChannelDrawer) {
            PlayerAuditC.drawerPreconnectOrigins(
                currentUrl = activePlaybackUrl,
                fallbackUrl = request.fallbackUrl,
                channelUrls = liveChannels.map { it.directUrl } +
                    request.liveSiblings.map { it.directUrl },
            ).forEach { origin -> PlaybackNet.preconnect(origin) }
        }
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
     * Subtitle search with stream-aware ranking (audit C).
     * The stream hint is title/ext only — never the
     * credential URL.
     */
    suspend fun searchSubtitlesRanked(
        title: String,
        language: String,
        imdbId: String?,
        season: Int?,
        episode: Int?,
    ): List<SubtitleSearch.Result> {
        // Provider fallback (IMDb/episode -> IMDb -> title)
        // lives inside SubtitleSearch.search; here results are
        // re-ranked for this episode/quality/hash instead of
        // provider order.
        val results = runCatching {
            SubtitleSearch.search(
                title = title,
                language = language,
                imdbId = imdbId,
                season = season,
                episode = episode,
            )
        }.getOrDefault(emptyList())
        return PlayerAuditC.rankSubtitles(
            results = results,
            season = season,
            episode = episode,
            streamHint = request.title + " " + request.ext,
        )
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
            val results = searchSubtitlesRanked(
                title = item.name,
                language = "ar",
                imdbId = imdbId,
                season = episode?.season,
                episode = episode?.episodeNum,
            )
            // Ranked fallback: a dead download or a
            // non-Arabic payload tries the next result
            // instead of casting without captions.
            for (candidate in results.take(3)) {
                val file = runCatching {
                    SubtitleSearch.download(
                        candidate, context.cacheDir, 0L,
                    )
                }.getOrNull() ?: continue
                val srt = runCatching {
                    SubtitleSearch.toSrt(
                        file.readBytes(), candidate.format,
                        subtitleDelayMs,
                    )
                }.getOrDefault("")
                if (srt.isNotBlank() &&
                    SubtitleSearch.isArabic(candidate.language, srt)
                ) {
                    return@runCatching srt.toByteArray(
                        Charsets.UTF_8,
                    )
                }
            }
            null
        }.getOrNull()
    }

    // Intro/credits timestamps for this episode (null = no data, no button).
    val skipSegmentsState = remember(request.url) {
        mutableStateOf<EpisodeSegments?>(null)
    }
    var skipSegments by skipSegmentsState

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
        if (!(request.type == ContentType.LIVE && !request.isCatchup)) {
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
                val liveNow = request.type == ContentType.LIVE &&
                    !request.isCatchup
                // Audit C: the next episode also goes through
                // the phone relay token URL. This is an
                // automatic transition with nobody present to
                // consent to a direct credential send, so when
                // no relay is available the episode resumes on
                // the phone at its exact spot instead of
                // leaking the login to the TV.
                val relay = DlnaRelay.start(
                    context = context,
                    upstreamUrl = activePlaybackUrl,
                    ext = request.ext,
                    userAgent = settings.effectiveUserAgent(),
                    headers = request.httpHeaders,
                    isLive = liveNow,
                )
                val route = CastCredentialGuard.route(
                    activePlaybackUrl,
                    relay?.url.orEmpty(),
                    directConsent = false,
                )
                if (route == CastCredentialGuard.Route
                        .NEEDS_CONSENT ||
                    route == CastCredentialGuard.Route.UNSUPPORTED
                ) {
                    releaseCast(token)
                    castActive = false
                    castStatus = CastCredentialGuard.DIRECT_WARNING
                    player.prepare()
                    if (!liveNow &&
                        request.resumePositionMs > 0L
                    ) {
                        exactPhoneSeekTo(request.resumePositionMs)
                    }
                    player.play()
                } else {
                    player.pause(); player.stop()
                    CastSupport.load(
                        session = session,
                        url = relay?.url ?: activePlaybackUrl,
                        title = request.title,
                        posterUrl = request.icon,
                        ext = request.ext,
                        isLive = liveNow,
                        startMs = if (liveNow) 0L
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
                            DlnaRelay.stop()
                            player.prepare()
                            if (!liveNow &&
                                request.resumePositionMs > 0L
                            ) {
                                exactPhoneSeekTo(
                                    request.resumePositionMs,
                                )
                            }
                            player.play()
                        }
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
    val castActiveUpdated = rememberUpdatedState(castActive)
    val dlnaActiveState = rememberUpdatedState(dlnaDevice != null)
    val dlnaPositionState = rememberUpdatedState(dlnaPositionMs)
    val dlnaDurationState = rememberUpdatedState(dlnaDurationMs)
    val castTokenUpdated = rememberUpdatedState(castToken)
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
        loadStartedAtMs = System.currentTimeMillis()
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
     * handoff stop, user paused). [errorCode]/[httpStatus] are
     * the player error that triggered this step, when there is
     * one: a failure that proves this copy is broken skips the
     * retry-same step and goes straight to another version /
     * container of the same title, at the same resume point.
     */
    fun attemptRecovery(
        reason: String,
        errorCode: Int? = null,
        httpStatus: Int? = null,
    ): Boolean {
        if (dlnaDevice != null || castActive || castGateHeld() ||
            localStoppedForHandoff || !player.playWhenReady
        ) {
            // Casting owns playback, a handoff stopped local, or
            // the user paused: never auto-recover over them.
            return false
        }
        if (recoveryAttempt == 0) {
            recoverySkipRetrySame =
                (errorCode != null &&
                    PlaybackRecovery.isDefinitiveCopyError(
                        errorCode, httpStatus,
                    )) ||
                    // First load stalled before ever playing and
                    // another copy exists: this copy already had
                    // its full stall window; the backoff before
                    // the alternate still frees the max-1 slot.
                    (reason == "stall" && !hasPlayedThisTitle &&
                        alternateTargets.isNotEmpty())
        }
        val canFlip = isLive &&
            PlaybackRecovery.flipLiveFormat(activePlaybackUrl) != null
        val backupTarget = PlaybackRecovery.backupTarget(
            activePlaybackUrl, request.url, request.fallbackUrl,
        )
        var action = PlaybackRecovery.nextAction(
            recoveryAttempt, canFlip, backupTarget != null,
            alternateTargets.size, recoverySkipRetrySame,
        )
        if (action == PlaybackRecovery.Action.GIVE_UP) return false
        // Next untried alternate; when every alternate was
        // already attempted (fresh budget after manual Retry),
        // fall through to the backup server or give up — never
        // reload a copy that already failed.
        val alternateTarget =
            if (action == PlaybackRecovery.Action.TRY_ALTERNATE) {
                alternateTargets.firstOrNull {
                    it != activePlaybackUrl &&
                        it !in triedAlternateUrls
                }
            } else {
                null
            }
        if (action == PlaybackRecovery.Action.TRY_ALTERNATE &&
            alternateTarget == null
        ) {
            if (backupTarget == null) return false
            action = PlaybackRecovery.Action.TRY_BACKUP
        }
        val attemptIndex = recoveryAttempt
        val maxAttempts = PlaybackRecovery.maxAttempts(
            canFlip, backupTarget != null,
            alternateTargets.size, recoverySkipRetrySame,
        )
        recoveryAttempt += 1
        if (alternateTarget != null) {
            triedAlternateUrls += alternateTarget
        }
        val targetUrl = when (action) {
            PlaybackRecovery.Action.FLIP_FORMAT ->
                PlaybackRecovery.flipLiveFormat(activePlaybackUrl)
                    ?: activePlaybackUrl
            PlaybackRecovery.Action.TRY_ALTERNATE ->
                alternateTarget ?: activePlaybackUrl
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
            PlaybackRecovery.Action.TRY_ALTERNATE ->
                "This copy failed — trying another version…"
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
                // Audit C: a dead Chromecast's relay token
                // must not keep serving the stream on the LAN.
                if (held.owner ==
                    CastOwnership.Owner.CHROMECAST
                ) {
                    DlnaRelay.stop()
                }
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
        if (!castActiveUpdated.value) {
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
            // Audit C: a Chromecast cast also owns the relay
            // now (the TV fetches through the phone), so
            // leaving this screen keeps it serving; the
            // stale-gate cleanup above tears it down when the
            // cast is found dead on re-entry.
            val castOwns = CastGate.currentToken()?.owner ==
                CastOwnership.Owner.DLNA ||
                CastGate.currentToken()?.owner ==
                CastOwnership.Owner.CHROMECAST ||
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
                    if (!hasPlayedThisTitle) {
                        Diagnostics.event("first_frame", durationMs = PlaybackIntelligence.firstFrameMs(loadStartedAtMs, System.currentTimeMillis()))
                    }
                    hasPlayedThisTitle = true
                    if (channelFormatKey.isNotBlank()) {
                        val rawServers = formatPrefs.getString("channel_servers", "").orEmpty()
                        val updatedServers = PlaybackIntelligence.updateServerMemory(rawServers, channelFormatKey, activePlaybackUrl == request.fallbackUrl && request.fallbackUrl.isNotBlank())
                        if (updatedServers != rawServers) formatPrefs.edit().putString("channel_servers", updatedServers).apply()
                    }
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
                    if (attemptRecovery(
                            "decoder", error.errorCode,
                        )
                    ) return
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
                // HTTP status first: a 404 proves this copy is
                // gone, so recovery skips retrying it and goes
                // straight to another version/container.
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
                if (PlaybackIntelligence.shouldSeekLiveEdge(error.errorCode, liveEdgeSeekTried)) {
                    liveEdgeSeekTried = true
                    errorText = null
                    isBuffering = true
                    runCatching { player.seekToDefaultPosition(); player.play() }
                    return
                }
                // Bounded auto-recovery (Batch A): retry, flip
                // live format, another version/container of the
                // same title, backup server — then stop and
                // show the real error below. Never an endless
                // loop on the single connection.
                if (!localStoppedForHandoff && attemptRecovery(
                        "error", error.errorCode, httpStatus,
                    )
                ) {
                    return
                }
                isBuffering = false
                isPlaying = false
                PlayerHolder.isPlaying = false
                // Real error: HTTP status / DNS / timeout /
                // decoder, sanitized so credentials in the
                // stream URL can never reach the screen.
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
            val textLang = PlayerSession.effectiveSubtitleLanguage(session.subtitleTrackLanguage, settings.preferredSubtitleLanguage)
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
            // Audit C: adaptive Auto cap from the first frame
            // (Data saver + metered only; see applyAdaptiveCap).
            val netSnapshot = NetworkMonitor.current(context)
            builder.setMaxVideoBitrate(
                PlayerAuditC.adaptiveCapBitrate(
                    dataSaver = settings.dataSaver,
                    connected = netSnapshot.connected,
                    metered = netSnapshot.metered,
                )
            )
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
        if (request.type == ContentType.LIVE) {
            playerScope.launch { delay(1_500); if (player.playbackState == Player.STATE_READY) onRecordHistory() }
        } else onRecordHistory()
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

    DisposableEffect(request.url) {
        NetworkMonitor.ensureStarted(context)
        var wasConnected = NetworkMonitor.snapshot.connected
        val listener: (com.neo.novastream.data.NetSnapshot) -> Unit = { snap ->
            applyAdaptiveCap()
            if (!wasConnected && snap.connected && errorText != null && player.playWhenReady && !localStoppedForHandoff) {
                Diagnostics.event("network_regain_retry")
                loadPlaybackUrl(activePlaybackUrl, recoveryResumeMs())
            }
            wasConnected = snap.connected
        }
        NetworkMonitor.addListener(listener)
        onDispose { NetworkMonitor.removeListener(listener) }
    }

    // Live EPG now/next for the overlay + live-edge bar.
    LaunchedEffect(request.itemId, request.type) {
        if (request.type == ContentType.LIVE) delay(1_200)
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
            } else if (castActiveUpdated.value) {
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
        val language = PlayerSession.effectiveSubtitleLanguage(session.subtitleLanguage, settings.preferredSubtitleLanguage)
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
            val results = searchSubtitlesRanked(
                title = item.name,
                language = language,
                imdbId = imdbId,
                season = episode?.season,
                episode = episode?.episodeNum,
            )
            if (results.isEmpty()) return@runCatching false
            // Applying is overlay-only now (no media-item
            // reload, no rebuffer), so it can land as soon as
            // the search returns — no stable-buffer wait.
            if (localStoppedForHandoff || dlnaDevice != null ||
                castActive
            ) {
                return@runCatching false
            }
            // Ranked fallback: dead/non-parsing downloads
            // try the next result (bounded, overlay-only).
            var appliedOk = false
            for (candidate in results.take(3)) {
                if (applyOnlineSubtitle(candidate)) {
                    appliedOk = true
                    break
                }
            }
            appliedOk
        }.getOrDefault(false)
        gestureHint = if (applied) {
            "Subtitles applied for this episode"
        } else {
            "Couldn't auto-load subtitles for this episode"
        }
    }

    // Bundled offline subtitle (download pack): parse local cues
    // before any online search; overlay only, no stream reload.
    LaunchedEffect(request.url, request.bundledSubtitleUri) {
        val uriText = request.bundledSubtitleUri
        if (uriText.isBlank() || session.subtitlesOff || appliedSubtitleUri.isNotBlank()) return@LaunchedEffect
        val cues = runCatching {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val bytes = context.contentResolver.openInputStream(Uri.parse(uriText))?.use { it.readBytes() } ?: ByteArray(0)
                ExternalSubtitles.parse(bytes, uriText.substringAfterLast('.', "srt"))
            }
        }.getOrDefault(emptyList())
        if (cues.isNotEmpty()) {
            appliedSubtitleUri = uriText
            appliedSubtitleMime = MimeTypes.APPLICATION_SUBRIP
            appliedSubtitleLanguage = request.bundledSubtitleLanguage.ifBlank { "ar" }
            appliedSubtitleLabel = "Arabic · downloaded"
            appliedSubtitleSource = "Downloaded subtitle"
            externalCues = cues
            externalCueText = ""
            externalActive = true
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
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
            val pollToken = castTokenUpdated.value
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
        if (autoNextCountdown == 5) {
            // ENDED: connection free. Prewarm next head into cache
            // during countdown; never while current plays (max-1).
            onNextEpisodeRequest()?.let { next ->
                if (!next.url.startsWith("file:") && !next.url.startsWith("content:")) {
                    PlaybackMediaCache.prewarmHead(context, next.url, settings.effectiveUserAgent(), next.httpHeaders)
                }
            }
        }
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

    // Watch Together sync host: PlayerWatchTogetherSync(refs)
    // is composed below, right before the player Box (same
    // effect order relative to every other effect).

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
                    PlayerSession.effectiveSubtitleLanguage("", settings.preferredSubtitleLanguage)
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

    val refs = PlayerRefs(
        subtitleDelayMsState = subtitleDelayMsState,
        useDelayProcessorState = useDelayProcessorState,
        rebuildResumeMsState = rebuildResumeMsState,
        isPlayingState = isPlayingState,
        isBufferingState = isBufferingState,
        errorTextState = errorTextState,
        positionMsState = positionMsState,
        durationMsState = durationMsState,
        showControlsState = showControlsState,
        controlsShownAtMsState = controlsShownAtMsState,
        lockedState = lockedState,
        inPipState = inPipState,
        resizeModeState = resizeModeState,
        speedState = speedState,
        showSpeedDialogState = showSpeedDialogState,
        showAudioDialogState = showAudioDialogState,
        showSubtitleDialogState = showSubtitleDialogState,
        showInfoDialogState = showInfoDialogState,
        tracksState = tracksState,
        gestureHintState = gestureHintState,
        swipeKindState = swipeKindState,
        swipeFractionState = swipeFractionState,
        swipeActiveState = swipeActiveState,
        showMoreDialogState = showMoreDialogState,
        showKeypadState = showKeypadState,
        showSleepDialogState = showSleepDialogState,
        showEqDialogState = showEqDialogState,
        sleepEndsAtState = sleepEndsAtState,
        statsOnState = statsOnState,
        autoNextCountdownState = autoNextCountdownState,
        eqPresetState = eqPresetState,
        dialogueBoostState = dialogueBoostState,
        sleepAtEpisodeEndState = sleepAtEpisodeEndState,
        showQualityDialogState = showQualityDialogState,
        pinchZoomState = pinchZoomState,
        pinchPanXState = pinchPanXState,
        pinchPanYState = pinchPanYState,
        equalizerState = equalizerState,
        scrubbingState = scrubbingState,
        scrubValueState = scrubValueState,
        bufferedMsState = bufferedMsState,
        playbackEndedState = playbackEndedState,
        aspectToastState = aspectToastState,
        audioDelayMsState = audioDelayMsState,
        showAudioDelayDialogState = showAudioDelayDialogState,
        subtitleSizeSpState = subtitleSizeSpState,
        subtitleColorNameState = subtitleColorNameState,
        subtitleBackgroundOnState = subtitleBackgroundOnState,
        subtitleBoldOnState = subtitleBoldOnState,
        subtitleOutlineOnState = subtitleOutlineOnState,
        showSubtitleSearchState = showSubtitleSearchState,
        subtitleLanguageState = subtitleLanguageState,
        subtitleResultsState = subtitleResultsState,
        subtitleStatusState = subtitleStatusState,
        subtitleBusyState = subtitleBusyState,
        showWatchTogetherState = showWatchTogetherState,
        activePlaybackUrlState = activePlaybackUrlState,
        recoveryAttemptState = recoveryAttemptState,
        localStoppedForHandoffState = localStoppedForHandoffState,
        handoffResumeMsState = handoffResumeMsState,
        droppedFramesTotalState = droppedFramesTotalState,
        bandwidthKbpsState = bandwidthKbpsState,
        appliedSubtitleUriState = appliedSubtitleUriState,
        appliedSubtitleLabelState = appliedSubtitleLabelState,
        appliedSubtitleSourceState = appliedSubtitleSourceState,
        externalCueTextState = externalCueTextState,
        externalActiveState = externalActiveState,
        castActiveState = castActiveState,
        castTokenState = castTokenState,
        castTitleMismatchState = castTitleMismatchState,
        dlnaTitleMismatchState = dlnaTitleMismatchState,
        showCastDialogState = showCastDialogState,
        castStatusState = castStatusState,
        castVolumeState = castVolumeState,
        castPlayingState = castPlayingState,
        dlnaDevicesState = dlnaDevicesState,
        dlnaDeviceState = dlnaDeviceState,
        dlnaPositionMsState = dlnaPositionMsState,
        dlnaDurationMsState = dlnaDurationMsState,
        dlnaStatusState = dlnaStatusState,
        dlnaDiagnosticsState = dlnaDiagnosticsState,
        dlnaBusyState = dlnaBusyState,
        dlnaVolumeState = dlnaVolumeState,
        dlnaPlayingState = dlnaPlayingState,
        dlnaSeekBusyState = dlnaSeekBusyState,
        showDlnaDiagnosticsState = showDlnaDiagnosticsState,
        lastSubtitleUrlState = lastSubtitleUrlState,
        lastSubtitleLanguageState = lastSubtitleLanguageState,
        epgProgramsState = epgProgramsState,
        showChannelDrawerState = showChannelDrawerState,
        catchupChannelState = catchupChannelState,
        catchupProgramsState = catchupProgramsState,
        skipSegmentsState = skipSegmentsState,
        context = context,
        activity = activity,
        session = session,
        player = player,
        haptics = haptics,
        playerScope = playerScope,
        delayPrefs = delayPrefs,
        delayKey = delayKey,
        audioDelayProcessor = audioDelayProcessor,
        wtSession = wtSession,
        currentLiveItem = currentLiveItem,
        saveContinueState = saveContinueState,
        isLive = isLive,
        exitPlayer = exitPlayer,
        audioManager = audioManager,
        subtitleLauncher = subtitleLauncher,
        request = request,
        settings = settings,
        liveChannels = liveChannels,
        liveCategories = liveCategories,
        favoriteLiveIds = favoriteLiveIds,
        recentLiveIds = recentLiveIds,
        onPlayRequest = onPlayRequest,
        onLastChannel = onLastChannel,
        onDownload = onDownload,
        onFetchEpg = onFetchEpg,
        onWatchTogetherSwitch = onWatchTogetherSwitch,
        onSelectChannel = onSelectChannel,
        onToggleFavoriteChannel = onToggleFavoriteChannel,
        onCatchupProgram = onCatchupProgram,
        onStartOver = onStartOver,
        onGoLive = onGoLive,
        onToggleBackgroundAudio = onToggleBackgroundAudio,
        onToggleDlnaArabicSubtitles = onToggleDlnaArabicSubtitles,
        onPersistAudio = onPersistAudio,
        saveSessionFn = { saveSession(it) },
        transportClickAllowedFn = { transportClickAllowed() },
        persistSubtitleStyleFn = { persistSubtitleStyle() },
        claimCastFn = { owner, mismatch -> claimCast(owner, mismatch) },
        markPendingCastNavFn = { markPendingCastNav() },
        navEpisodeFn = { navEpisode(it) },
        navZapFn = { navZap(it) },
        navZapIndexFn = { navZapIndex(it) },
        releaseCastFn = { releaseCast(it) },
        castGateHeldFn = { castGateHeld() },
        dlnaArabicSrtBytesFn = { dlnaArabicSrtBytes() },
        requestDlnaSeekFn = { requestDlnaSeek(it) },
        requestDlnaSeekByFn = { requestDlnaSeekBy(it) },
        toggleDlnaPlayPauseFn = { toggleDlnaPlayPause() },
        toggleCastPlayPauseFn = { toggleCastPlayPause() },
        transportSeekByFn = { transportSeekBy(it) },
        transportSeekToFn = { transportSeekTo(it) },
        exactPhoneSeekToFn = { targetMs, toleranceMs -> exactPhoneSeekTo(targetMs, toleranceMs) },
        loadPlaybackUrlFn = { url, resumeMs, hint -> loadPlaybackUrl(url, resumeMs, hint) },
        recoveryResumeMsFn = { recoveryResumeMs() },
        stopLocalForHandoffFn = { stopLocalForHandoff(it) },
        applyOnlineSubtitleFn = { applyOnlineSubtitle(it) },
        setSubtitleDelayFn = { setSubtitleDelay(it) },
        currentPersistProgressFn = { currentPersistProgress() },
        takeScreenshotFn = { takeScreenshot() },
    )
    PlayerWatchTogetherSync(refs)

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

        PlayerGestureLayer(refs)

        PlayerSubtitleOverlay(refs)

        PlayerBufferingIndicator(refs)

        PlayerSwipeIndicator(refs)

        PlayerGestureHint(refs)

        PlayerAspectToast(refs)

        PlayerStatsOverlay(refs)

        PlayerSkipSegmentsOverlay(refs)

        PlayerAutoNextOverlay(refs)

        PlayerErrorOverlay(refs)

        PlayerLockedOverlay(refs)

        PlayerControlsOverlay(refs)
    }

    PlayerSpeedDialog(refs)

    PlayerTrackDialog(refs)

    PlayerInfoDialog(refs)

    PlayerMoreSheet(refs)

    PlayerChannelDrawerAndCatchup(refs)

    PlayerAudioDelayDialog(refs)

    PlayerSubtitleSearchDialog(refs)

    PlayerCastDialog(refs)

    PlayerWatchTogetherSheetHost(refs)

    PlayerKeypadDialog(refs)

    PlayerQualityDialog(refs)

    PlayerSleepDialog(refs)

    PlayerEqDialog(refs)
}





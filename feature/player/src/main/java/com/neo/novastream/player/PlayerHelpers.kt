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
import androidx.media3.common.VideoSize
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
fun pipRemoteActions(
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
fun pipAspectRatio(player: ExoPlayer): Rational {
    val vf = player.videoFormat
    val ratio = if (vf != null && vf.width > 0 && vf.height > 0) {
        (vf.width.toFloat() / vf.height.toFloat()).coerceIn(0.42f, 2.39f)
    } else 16f / 9f
    return Rational((ratio * 1000).toInt().coerceAtLeast(1), 1000)
}

/**
 * Apply an aspect mode to the REAL video frame, immediately.
 *
 * Root cause of "aspect ratio doesn't change the picture"
 * (Mohammed, v1.2.249): the mode was only written inside the
 * Compose AndroidView update lambda. That lambda is not a
 * composition read, so tapping Fit/Fill/Zoom changed the label
 * and toast but nothing guaranteed the update lambda re-ran --
 * while paused (position frozen) no incidental recomposition
 * ever applied it. And if PlayerView's internal video-size
 * listener had not set the content frame aspect yet, every mode
 * measured full-screen identically.
 *
 * This helper is called from a LaunchedEffect keyed on the mode
 * and the tracked video aspect, so a tap applies on the next
 * frame, playing or paused. It also sets the content frame's
 * aspect ratio explicitly from the player's real video size.
 */
private const val ROTATION_QUARTER_TURN = 90
private const val ROTATION_THREE_QUARTER_TURN = 270

/** Video aspect incl. pixel aspect and unapplied rotation. */
fun videoAspectOf(size: VideoSize): Float {
    if (size.width <= 0 || size.height <= 0) return 0f
    var aspect = size.width.toFloat() / size.height.toFloat() *
        size.pixelWidthHeightRatio
    if (size.unappliedRotationDegrees == ROTATION_QUARTER_TURN ||
        size.unappliedRotationDegrees == ROTATION_THREE_QUARTER_TURN
    ) {
        aspect = 1f / aspect
    }
    return if (aspect > 0f) aspect else 0f
}

@androidx.media3.common.util.UnstableApi
fun applyAspectMode(
    view: PlayerView,
    mode: Int,
    videoAspect: Float,
) {
    view.resizeMode = mode
    val frame = view.findViewById<AspectRatioFrameLayout>(
        androidx.media3.ui.R.id.exo_content_frame,
    )
    if (frame != null) {
        if (videoAspect > 0f) frame.setAspectRatio(videoAspect)
        frame.setResizeMode(mode)
        frame.requestLayout()
    }
    view.requestLayout()
    view.invalidate()
}

fun Activity.clearAutoPipParams() {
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

fun formatTime(ms: Long): String {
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
fun Modifier.playerCenterControls(
    landscape: Boolean,
    alpha: Float,
): Modifier = graphicsLayer {
    this.alpha = alpha
    translationY =
        CatalogQuery.playerCenterOffsetDp(landscape).dp.toPx()
}


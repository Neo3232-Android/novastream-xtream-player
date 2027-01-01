package com.neo.novastream.player

import com.neo.novastream.ui.L10n
import com.neo.novastream.ui.LocalEffectiveFontScale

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
import androidx.compose.foundation.Image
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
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
import com.neo.novastream.ui.novaSeekSemantics
import com.neo.novastream.ui.pressBounce
import androidx.compose.foundation.interaction.MutableInteractionSource
import kotlinx.coroutines.delay

/**
 * Premium selectable row for player sheets (v1.2.95): glass
 * surface, gradient check disc when selected. Replaces the
 * plain TextButton lists (aspect/speed/tracks/sleep/EQ...).
 */
/** Glass bottom sheet used for every player menu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SheetOption(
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
                L10n.t(label),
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
                    maxLines = if (
                        LocalEffectiveFontScale.current >= 1.3f
                    ) 3 else 1,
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
                    Icons.Filled.Check, contentDescription = L10n.t("Selected"),
                    tint = Color.White, modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

/** Label/value row for info sheets (stream info, diagnostics). */
@Composable
fun SheetInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(NovaColors.InkCardSoft)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            L10n.t(label),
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
fun MoreGroup(
    label: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            L10n.t(label).uppercase(L10n.locale()),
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
fun MoreRow(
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
            L10n.t(label),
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
fun CastControls(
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
    // Live: no fake seeker (the 4h file illusion is for the TV,
    // not a real position) and no ±10s — channel controls take
    // their place beside play/pause (Mohammed 2026-12-24).
    isLive: Boolean = false,
) {
    var showChannelList by remember { mutableStateOf(false) }
    var castScrubbing by remember { mutableStateOf(false) }
    var castScrubFraction by remember { mutableFloatStateOf(0f) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!isLive && durationMs > 0L) {
            // Physical LTR seek (fill/thumb/times) even in RTL.
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                val fraction = (positionMs.toFloat() /
                    durationMs.toFloat()).coerceIn(0f, 1f)
                val shownMs = if (castScrubbing) {
                    (castScrubFraction * durationMs).toLong()
                } else positionMs
                NovaSlider(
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
                    description = L10n.t("Seek on TV"),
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
        }
        if (isLive) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(
                            NovaColors.LiveRed.copy(alpha = 0.18f),
                        )
                        .border(
                            1.dp,
                            NovaColors.LiveRed.copy(alpha = 0.7f),
                            RoundedCornerShape(50),
                        )
                        .padding(
                            horizontal = 14.dp, vertical = 7.dp,
                        ),
                ) {
                    Text(
                        L10n.t("● LIVE"),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.sp,
                        color = NovaColors.LiveRed,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    L10n.t("On TV now"),
                    style = MaterialTheme.typography.bodySmall,
                    color = NovaColors.Cyan,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = if (isLive) {
                Arrangement.Center
            } else {
                Arrangement.spacedBy(10.dp)
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isLive && channelNames.size > 1) {
                CastChannelOrb(
                    icon = Icons.Filled.KeyboardArrowDown,
                    description = "Previous channel",
                ) { onPrevChannel() }
                Spacer(Modifier.width(36.dp))
            } else if (!isLive) {
            CastPillButton(
                label = "-10s",
                icon = Icons.Filled.Replay10,
                modifier = Modifier.weight(1f),
                enabled = true,
            ) { onSeekBy(-10_000L) }
            } else {
                Spacer(Modifier.weight(1f))
            }
            Box(
                modifier = Modifier
                    .size(if (isLive) 64.dp else 58.dp)
                    .shadow(
                        if (isLive) 14.dp else 0.dp,
                        CircleShape,
                        clip = false,
                        ambientColor = NovaColors.Magenta,
                        spotColor = NovaColors.Cyan,
                    )
                    .clip(CircleShape)
                    .background(NovaColors.accentGradientDiagonal)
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
                        L10n.t("Pause on TV")
                    } else {
                        L10n.t("Play on TV")
                    },
                    tint = Color.White,
                    modifier = Modifier.size(30.dp),
                )
            }
            if (isLive && channelNames.size > 1) {
                Spacer(Modifier.width(36.dp))
                CastChannelOrb(
                    icon = Icons.Filled.KeyboardArrowUp,
                    description = "Next channel",
                ) { onNextChannel() }
            } else if (!isLive) {
                CastPillButton(
                    label = "+10s",
                    icon = Icons.Filled.Forward10,
                    modifier = Modifier.weight(1f),
                    enabled = true,
                ) { onSeekBy(10_000L) }
            } else {
                Spacer(Modifier.weight(1f))
            }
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
                Text(L10n.t("Seeking on TV…"),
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
            CastChannelsButton(
                label = if (showChannelList) {
                    "Hide list"
                } else {
                    "Channels"
                },
            ) { showChannelList = !showChannelList }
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
                                Text(L10n.t("On TV"),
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
        // Physical LTR volume slider even in RTL.
        CompositionLocalProvider(
            LocalLayoutDirection provides LayoutDirection.Ltr,
        ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.VolumeUp,
                contentDescription = L10n.t("TV volume"),
                tint = NovaColors.TextSecondary,
                modifier = Modifier.size(18.dp),
            )
            NovaSlider(
                value = volume.coerceIn(0f, 1f),
                onValueChange = onVolume,
                onValueChangeFinished = onVolumeFinished,
                valueRange = 0f..1f,
                modifier = Modifier.weight(1f),
                description = "TV volume",
            )
        }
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
                .padding(vertical = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(L10n.t("Stop · resume on phone"),
                fontWeight = FontWeight.Bold,
                color = NovaColors.TextPrimary,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/** Approved live cast fit (Mohammed 2026-12-25): icon-only
 *  dark-glass channel orbs with the sheet's Nebula ring. */
@Suppress("FunctionNaming") // Compose convention
@Composable
fun CastChannelOrb(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(54.dp)
            .shadow(
                10.dp,
                CircleShape,
                clip = false,
                ambientColor = NovaColors.Magenta,
                spotColor = NovaColors.Cyan,
            )
            .clip(CircleShape)
            .background(NovaColors.InkCardSoft)
            .border(1.5.dp, NovaColors.accentGradient, CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = L10n.t(description),
            tint = Color.White,
            modifier = Modifier.size(34.dp),
        )
    }
}

/** Approved Channels pill: Aurora fill/border from the app
 *  theme, chosen dots-and-lines medallion, centred as one group. */
@Suppress("FunctionNaming") // Compose convention
@Composable
fun CastChannelsButton(label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .clip(RoundedCornerShape(50))
            .background(NovaColors.auroraButtonFill)
            .border(
                1.5.dp,
                NovaColors.auroraButtonBorder,
                RoundedCornerShape(50),
            )
            .clickable { onClick() }
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(NovaColors.accentGradientDiagonal),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.List,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(23.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            L10n.t(label),
            fontWeight = FontWeight.ExtraBold,
            fontSize = 17.sp,
            color = NovaColors.TextPrimary,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
fun CastPillButton(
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
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 8.dp),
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
            L10n.t(label),
            fontWeight = FontWeight.ExtraBold,
            fontSize = 15.sp,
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
fun PlayerSheet(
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
                .heightIn(
                    max = (
                        androidx.compose.ui.platform
                            .LocalConfiguration.current
                            .screenHeightDp * 0.92f
                        ).dp,
                )
                .navigationBarsPadding()
                .padding(horizontal = 22.dp, vertical = 10.dp),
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
            // D fitting: only the body scrolls; title and the
            // confirm row stay pinned on-screen.
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) { text() }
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
fun NovaSeekBar(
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
    // Local-download scrub thumbnail (integration K,
    // PREVIEW OWED): rides inside the existing time bubble.
    // Null (remote/live) keeps the exact current design.
    scrubThumbnail: androidx.compose.ui.graphics.ImageBitmap? = null,
    reserveThumbnailSpace: Boolean = false,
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
    // Physical LTR seek always: gesture offset.x, fill, thumb,
    // bubble, ripple and elapsed/remaining times stay left->right
    // in RTL; without this the fill anchors right while the
    // thumb/gesture stay physical and they disagree.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    Column {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                // TalkBack seek semantics (audit D): one
                // focusable node, spoken position, set-progress
                // and ±10s actions. minTouchHeight pins the
                // exact current visual height (38/52dp) — no
                // design change.
                .novaSeekSemantics(
                    positionMs = if (scrubbing) {
                        (scrubValue * durationMs).toLong()
                    } else {
                        positionMs
                    },
                    durationMs = durationMs,
                    onSeekToFraction = onTapSeek,
                    onSeekByMs = { deltaMs ->
                        if (durationMs > 0L) {
                            val baseMs = if (scrubbing) {
                                (scrubValue * durationMs).toLong()
                            } else {
                                positionMs
                            }
                            onTapSeek(
                                ((baseMs + deltaMs).toFloat() /
                                    durationMs.toFloat())
                                    .coerceIn(0f, 1f),
                            )
                        }
                    },
                    minTouchHeight = if (compact) 38.dp else 52.dp,
                )
                .height(
                    when {
                        scrubbing && reserveThumbnailSpace ->
                            if (compact) 114.dp else 128.dp
                        compact -> 38.dp
                        else -> 52.dp
                    },
                )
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
                        .clip(
                            RoundedCornerShape(
                                if (reserveThumbnailSpace) {
                                    18.dp
                                } else {
                                    50.dp
                                },
                            ),
                        )
                        .background(Color.Black.copy(alpha = 0.72f))
                        .border(
                            1.dp, Color.White.copy(alpha = 0.25f),
                            RoundedCornerShape(
                                if (reserveThumbnailSpace) {
                                    18.dp
                                } else {
                                    50.dp
                                },
                            ),
                        )
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                ) {
                    Column(
                        horizontalAlignment =
                            Alignment.CenterHorizontally,
                    ) {
                        if (reserveThumbnailSpace) {
                            // Same 124dp bubble width; frame
                            // above the exact existing time
                            // text. Empty space (not a spinner)
                            // until the local frame lands, so
                            // the bubble never jumps.
                            Box(
                                modifier = Modifier
                                    .size(
                                        width = 100.dp,
                                        height = 56.dp,
                                    )
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        Color.White.copy(
                                            alpha = 0.10f,
                                        ),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                scrubThumbnail?.let { thumb ->
                                    Image(
                                        bitmap = thumb,
                                        contentDescription = null,
                                        contentScale =
                                            androidx.compose.ui
                                                .layout.ContentScale
                                                .Crop,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clip(
                                                RoundedCornerShape(
                                                    12.dp,
                                                ),
                                            ),
                                    )
                                }
                            }
                            Spacer(Modifier.height(5.dp))
                        }
                        Text(
                            "${formatTime(previewMs)} / -${formatTime(durationMs - previewMs)}",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            style = tabular,
                            maxLines = 1,
                        )
                    }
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
                        .align(androidx.compose.ui.AbsoluteAlignment.CenterLeft)
                        .fillMaxWidth(bufferedFraction)
                        .height(12.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.38f)),
                )
                Box(
                    modifier = Modifier
                        .align(androidx.compose.ui.AbsoluteAlignment.CenterLeft)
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
                    .align(androidx.compose.ui.AbsoluteAlignment.BottomLeft)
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
}

/** Live-edge indicator: EPG programme progress when available. */
@Composable
fun LiveEdgeBar(nowProgram: EpgProgram?, nowSec: Long) {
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
                nowProgram?.title ?: L10n.t("Live edge"),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (nowProgram != null) {
                val fmt = remember(L10n.arabic) {
                    // App language, not system (audit2 #44).
                    java.text.SimpleDateFormat(
                        "HH:mm", L10n.locale(),
                    )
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
        // Progress fill is physical LTR even in RTL; the title
        // row above keeps the locale direction.
        CompositionLocalProvider(
            LocalLayoutDirection provides LayoutDirection.Ltr,
        ) {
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
}

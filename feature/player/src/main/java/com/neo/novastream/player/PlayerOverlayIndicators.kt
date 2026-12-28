package com.neo.novastream.player

import com.neo.novastream.ui.L10n

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neo.novastream.ui.subtitleComposeColor
import com.neo.novastream.ui.NovaLogo
import com.neo.novastream.ui.NovaColors
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.BoxScope

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun BoxScope.PlayerSubtitleOverlay(refs: PlayerRefs) {
    // Searched/local subtitle overlay (no stream reload).
    // Same size/colour/background choices as embedded
    // subtitles; sits above the gesture layer, below
    // controls, and never intercepts touches.
    if (refs.externalActive && refs.externalCueText.isNotBlank() && !refs.inPip) {
        val cueColor = subtitleComposeColor(refs.subtitleColorName)
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(
                    start = 24.dp, end = 24.dp,
                    bottom = if (refs.showControls) 118.dp else 40.dp,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                refs.externalCueText,
                color = cueColor,
                fontSize = refs.subtitleSizeSp.sp,
                fontWeight = if (refs.subtitleBoldOn) {
                    FontWeight.Bold
                } else {
                    FontWeight.Normal
                },
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyLarge.copy(
                    shadow = if (refs.subtitleOutlineOn) {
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
                        if (refs.subtitleBackgroundOn) {
                            Color.Black.copy(alpha = 0.63f)
                        } else {
                            Color.Transparent
                        }
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun BoxScope.PlayerBufferingIndicator(refs: PlayerRefs) {
    if (refs.isBuffering && refs.errorText == null && !refs.inPip) {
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
}

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun BoxScope.PlayerSwipeIndicator(refs: PlayerRefs) {
    // Premium swipe indicator: vertical glass pill on the swiped
    // side, spring-smoothed fill, icon + percent, clean fade.
    if (refs.swipeKind != null && !refs.inPip) {
        val targetAlpha = if (refs.swipeActive) 1f else 0f
        val alpha by animateFloatAsState(
            targetAlpha, tween(if (refs.swipeActive) 120 else 450),
            label = "swipeAlpha",
        )
        val fill by animateFloatAsState(
            refs.swipeFraction,
            androidx.compose.animation.core.spring(
                dampingRatio = 0.85f, stiffness = 420f,
            ),
            label = "swipeFill",
        )
        LaunchedEffect(refs.swipeActive, refs.swipeKind) {
            if (!refs.swipeActive) {
                delay(500)
                refs.swipeKind = null
            }
        }
        if (alpha > 0.01f) {
            Column(
                modifier = Modifier
                    .align(
                        if (refs.swipeKind == "brightness")
                            androidx.compose.ui.AbsoluteAlignment.CenterLeft
                        else androidx.compose.ui.AbsoluteAlignment.CenterRight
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
                    if (refs.swipeKind == "brightness")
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
                    "${(refs.swipeFraction * 100).toInt()}%",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun BoxScope.PlayerGestureHint(refs: PlayerRefs) {
    refs.gestureHint?.let { hint ->
        // Seek badge lives on its own side (approved):
        // -10 left, +10 right, premium gradient rim, no
        // ripple and never over the center buffering ring.
        val seekBack = hint.startsWith("-10s")
        val seekForward = hint.startsWith("+10s")
        Surface(
            modifier = Modifier
                .align(
                    when {
                        seekBack -> androidx.compose.ui.AbsoluteAlignment.CenterLeft
                        seekForward -> androidx.compose.ui.AbsoluteAlignment.CenterRight
                        else -> Alignment.Center
                    }
                )
                .offset(x = when {
                    seekBack -> 28.dp
                    seekForward -> (-28).dp
                    else -> 0.dp
                }),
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
                Text(L10n.t(hint), color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun BoxScope.PlayerAspectToast(refs: PlayerRefs) {
    // Stylish aspect-ratio toast: gradient-rimmed glass pill
    // naming the mode the tap just changed to (Fit/Fill/Zoom).
    AnimatedVisibility(
        visible = refs.aspectToast != null && !refs.inPip,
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
        val toast = refs.aspectToast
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
}

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun BoxScope.PlayerStatsOverlay(refs: PlayerRefs) {
    if (refs.statsOn && !refs.inPip) {
        val vf = refs.player.videoFormat
        val af = refs.player.audioFormat
        val snapshot = PlaybackStats.Snapshot(
            stateLabel = when {
                refs.errorText != null -> "Error"
                refs.localStoppedForHandoff -> "Stopped"
                refs.isBuffering -> "Buffering"
                refs.isPlaying -> "Playing"
                else -> "Paused"
            },
            formatLabel = PlaybackStats.formatLabel(
                refs.activePlaybackUrl, refs.request.ext,
            ),
            serverLabel = PlaybackStats.serverLabel(
                refs.activePlaybackUrl, refs.request.url,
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
            bufferedAheadMs = (refs.bufferedMs - refs.positionMs)
                .coerceAtLeast(0L),
            bufferedPercent = refs.player.bufferedPercentage,
            bandwidthKbps = refs.bandwidthKbps,
            droppedFrames = refs.droppedFramesTotal,
            speed = refs.speed,
            channelNumber = refs.request.channelNumber,
            recoveryAttempts = refs.recoveryAttempt,
        )
        Surface(
            modifier = Modifier
                // Physical left in RTL too (player overlays do
                // not mirror; seek badges/swipe pills likewise).
                .align(androidx.compose.ui.AbsoluteAlignment.TopLeft)
                .padding(top = 64.dp).offset(x = 12.dp),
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
}

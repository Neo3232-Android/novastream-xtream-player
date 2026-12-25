package com.neo.novastream.player

import com.neo.novastream.ui.L10n

import android.app.PictureInPictureParams
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalAnimationApi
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.neo.novastream.ui.R
import androidx.compose.ui.res.stringResource
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.ui.AnimationPrefs
import com.neo.novastream.ui.GlassIconButton
import com.neo.novastream.ui.LiveBadge
import com.neo.novastream.ui.PosterImage
import com.neo.novastream.ui.NovaColors
import com.neo.novastream.ui.pressBounce
import androidx.compose.foundation.interaction.MutableInteractionSource
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.BoxScope

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun BoxScope.PlayerControlsOverlay(refs: PlayerRefs) {
    val nowSec = System.currentTimeMillis() / 1000
    val nowProgram = refs.epgPrograms.firstOrNull { it.start <= nowSec && nowSec < it.end }
    val nextProgram = refs.epgPrograms.firstOrNull { it.start > nowSec }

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
    val controlsTarget = refs.showControls && !refs.locked && !refs.inPip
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
                    contentDescription = L10n.t("Back"),
                    onClick = refs.exitPlayer,
                    size = 46.dp,
                    iconSize = 22.dp,
                )
                if (refs.request.icon.isNotBlank() || refs.isLive) {
                    Spacer(Modifier.width(10.dp))
                    PosterImage(
                        url = refs.request.icon,
                        type = refs.request.type,
                        title = refs.request.title,
                        fitLogo = refs.isLive,
                        fallbackArt = !refs.isLive,
                        fallbackItem = com.neo.novastream.data.StreamItem(
                            id = refs.request.itemId,
                            name = refs.request.title,
                            icon = refs.request.icon,
                            type = refs.request.type,
                            canonicalId = refs.request.canonicalId,
                            releaseDate = if (
                                refs.request.releaseYear > 0
                            ) {
                                refs.request.releaseYear.toString()
                            } else "",
                        ),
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
                        refs.request.title,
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
                        refs.request.channelNumber > 0 -> "Channel ${refs.request.channelNumber}"
                        refs.request.isCatchup -> "Catch-up"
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
                if (refs.isLive) {
                    LiveBadge()
                    Spacer(Modifier.width(8.dp))
                }
                CastButton()
                Spacer(Modifier.width(8.dp))
                GlassIconButton(
                    icon = Icons.Filled.Groups,
                    contentDescription = L10n.t("Watch Together"),
                    onClick = { refs.showWatchTogether = true },
                    size = 46.dp,
                    iconSize = 22.dp,
                )
                Spacer(Modifier.width(8.dp))
                GlassIconButton(
                    icon = Icons.Filled.PictureInPictureAlt,
                    contentDescription = L10n.t("Picture in picture"),
                    onClick = {
                        // Manual PiP: always available while player is open.
                        if (CatalogQuery.shouldManualPip(PlayerHolder.playerActive)) {
                            val builder = PictureInPictureParams.Builder()
                                .setAspectRatio(pipAspectRatio(refs.player))
                                .setActions(
                                    pipRemoteActions(
                                        refs.context, refs.isPlaying, refs.isLive,
                                    )
                                )
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                builder.setAutoEnterEnabled(false)
                            }
                            runCatching {
                                refs.activity?.enterPictureInPictureMode(builder.build())
                            }
                        }
                    },
                    size = 46.dp,
                    iconSize = 22.dp,
                )
                Spacer(Modifier.width(8.dp))
                GlassIconButton(
                    icon = Icons.Filled.LockOpen,
                    contentDescription = L10n.t("Lock controls"),
                    onClick = { refs.locked = true; refs.showControls = false },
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
            if (refs.request.episodes.isNotEmpty()) {
                GlassIconButton(
                    icon = Icons.Filled.SkipPrevious,
                    contentDescription = L10n.t("Previous episode"),
                    onClick = { refs.navEpisode(-1) },
                    size = if (landscape) 42.dp else 48.dp,
                    iconSize = 28.dp,
                )
            }
            if (!refs.isLive) {
                GlassIconButton(
                    icon = Icons.Filled.Replay10,
                    contentDescription = L10n.t("Back 10 seconds"),
                    onClick = {
                        if (refs.transportClickAllowed()) {
                            refs.transportSeekBy(-10_000L)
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
                        if (!refs.transportClickAllowed()) {
                            // Tap that showed/hid controls landing
                            // on the fading center button: ignore.
                        } else if (refs.castGateHeld() &&
                            refs.dlnaDevice == null && !refs.castActive
                        ) {
                            refs.gestureHint = "Sending to TV…"
                        } else if (refs.dlnaDevice != null) {
                            refs.toggleDlnaPlayPause()
                        } else if (refs.castActive) {
                            refs.toggleCastPlayPause()
                        } else if (refs.localStoppedForHandoff) {
                            refs.loadPlaybackUrl(
                                refs.activePlaybackUrl, refs.handoffResumeMs,
                            )
                        } else if (refs.player.isPlaying) {
                            refs.player.pause()
                        } else {
                            // Buffering tap = play intent;
                            // playWhenReady here paused a
                            // buffering title (v1.2.197).
                            refs.player.play()
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                val playPop = animateFloatAsState(
                    targetValue = if (refs.isPlaying) 1f else 1.28f,
                    animationSpec = AnimationPrefs.popSpec(),
                    label = "playIconPop",
                )
                Icon(
                    if (refs.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (refs.isPlaying) L10n.t("Pause") else L10n.t("Play"),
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
            if (!refs.isLive) {
                GlassIconButton(
                    icon = Icons.Filled.Forward10,
                    contentDescription = L10n.t("Forward 10 seconds"),
                    onClick = {
                        if (refs.transportClickAllowed()) {
                            refs.transportSeekBy(10_000L)
                        }
                    },
                    size = if (landscape) 46.dp else 54.dp,
                    iconSize = 32.dp,
                )
            }
            if (refs.request.episodes.isNotEmpty()) {
                GlassIconButton(
                    icon = Icons.Filled.SkipNext,
                    contentDescription = L10n.t("Next episode"),
                    onClick = { refs.navEpisode(1) },
                    size = if (landscape) 42.dp else 48.dp,
                    iconSize = 28.dp,
                )
            }
        }

        // Channel zap (live) + channel drawer (Batch B)
        if (refs.request.liveSiblings.size > 1 ||
            refs.liveChannels.size > 1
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
                    contentDescription = L10n.t("Next channel"),
                    onClick = { refs.navZap(1) },
                    size = 48.dp,
                    iconSize = 26.dp,
                )
                if (refs.liveChannels.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    GlassIconButton(
                        icon = Icons.Filled.List,
                        contentDescription = L10n.t("Channel list"),
                        onClick = { refs.showChannelDrawer = true },
                        size = 48.dp,
                        iconSize = 26.dp,
                    )
                }
                Spacer(Modifier.height(12.dp))
                GlassIconButton(
                    icon = Icons.Filled.KeyboardArrowDown,
                    contentDescription = L10n.t("Previous channel"),
                    onClick = { refs.navZap(-1) },
                    size = 48.dp,
                    iconSize = 26.dp,
                )
            }
        }

        // Legacy fixed-seconds skip, only when timestamp segments are
        // off (with them on, no data for an episode means no button).
        if (!refs.settings.skipSegmentsEnabled && !refs.isLive &&
            refs.positionMs < 180_000 && refs.durationMs > 0
        ) {
            TextButton(
                onClick = {
                    refs.transportSeekBy(
                        refs.settings.skipIntroSeconds * 1000L,
                    )
                    refs.gestureHint = "Skipped ${refs.settings.skipIntroSeconds}s"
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
                Text(L10n.t("Skip intro +${refs.settings.skipIntroSeconds}s"),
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
                if (refs.isLive) {
                    LiveEdgeBar(nowProgram = nowProgram, nowSec = nowSec)
                } else if (refs.durationMs > 0) {
                    if (refs.request.isCatchup) {
                        Text(L10n.t("Catch-up · behind live"),
                            color = NovaColors.LiveRed,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                    // Scrub thumbnail: local downloads only
                    // (ScrubThumbnails policy), bucket-keyed
                    // so dragging does not extract per pixel.
                    val scrubContext =
                        androidx.compose.ui.platform
                            .LocalContext.current
                    val scrubBucket = if (refs.scrubbing) {
                        PlayerAuditC.scrubThumbnailBucketMs(
                            (refs.scrubValue * refs.durationMs)
                                .toLong(),
                            refs.durationMs,
                        )
                    } else {
                        -1L
                    }
                    val scrubThumb by produceState<
                        androidx.compose.ui.graphics.ImageBitmap?
                    >(
                        initialValue = null,
                        refs.request.url, scrubBucket,
                        refs.durationMs,
                    ) {
                        value = if (scrubBucket >= 0L) {
                            ScrubThumbnails.thumbnail(
                                scrubContext,
                                refs.request.url,
                                scrubBucket,
                                refs.durationMs,
                            )
                        } else {
                            null
                        }
                    }
                    NovaSeekBar(
                        compact = landscape,
                        scrubThumbnail = scrubThumb,
                        reserveThumbnailSpace =
                            ScrubThumbnails.allowed(
                                refs.request.url,
                            ),
                        positionMs = refs.positionMs,
                        durationMs = refs.durationMs,
                        bufferedMs = refs.bufferedMs,
                        scrubbing = refs.scrubbing,
                        scrubValue = refs.scrubValue,
                        onScrubStart = { fraction ->
                            refs.scrubbing = true
                            refs.scrubValue = fraction
                        },
                        onScrub = { fraction -> refs.scrubValue = fraction },
                        onScrubEnd = {
                            val target =
                                (refs.scrubValue * refs.durationMs).toLong()
                            refs.transportSeekTo(target)
                            refs.scrubbing = false
                        },
                        onTapSeek = { fraction ->
                            val target =
                                (fraction * refs.durationMs).toLong()
                            refs.transportSeekTo(target)
                        },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { refs.showSpeedDialog = true }) {
                        Icon(Icons.Filled.Speed, contentDescription = L10n.t("Playback speed"), tint = Color.White)
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "${refs.speed}x",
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
                                    .nextAspectMode(refs.resizeMode)
                                refs.resizeMode = next
                                refs.pinchZoom = 1f
                                refs.pinchPanX = 0f
                                refs.pinchPanY = 0f
                                refs.saveSession {
                                    it.copy(resizeMode = next)
                                }
                                refs.aspectToast = CatalogQuery
                                    .aspectModeLabel(next)
                            },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                Icons.Filled.AspectRatio,
                                "Aspect ratio: " +
                                    CatalogQuery
                                        .aspectModeLabel(refs.resizeMode)
                                        .first +
                                    ". Tap to change",
                                tint = Color.White,
                            )
                        }
                        IconButton(onClick = { refs.showAudioDialog = true }, modifier = Modifier.size(48.dp)) {
                            Icon(
                                Icons.Filled.Audiotrack, "Audio tracks",
                                tint = Color.White,
                            )
                        }
                        IconButton(onClick = { refs.showSubtitleDialog = true }, modifier = Modifier.size(48.dp)) {
                            Icon(
                                Icons.Filled.Subtitles, "Subtitles",
                                tint = Color.White,
                            )
                        }
                        IconButton(onClick = { refs.showMoreDialog = true }, modifier = Modifier.size(48.dp)) {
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

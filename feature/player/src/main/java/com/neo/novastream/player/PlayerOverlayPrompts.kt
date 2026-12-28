package com.neo.novastream.player

import com.neo.novastream.ui.L10n

import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.neo.novastream.ui.R
import androidx.compose.ui.res.stringResource
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.SkipSegments
import com.neo.novastream.ui.GlassIconButton
import com.neo.novastream.ui.NovaColors
import androidx.compose.foundation.layout.BoxScope

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun BoxScope.PlayerSkipSegmentsOverlay(refs: PlayerRefs) {
    // Skip Intro / Next Episode (timestamp databases): shown even
    // when controls are hidden, only inside the actual segment.
    // Re-validated against the real duration; no data = no button.
    val activeSegments = if (refs.settings.skipSegmentsEnabled && !refs.inPip && !refs.locked) {
        refs.skipSegments?.let { SkipSegments.validate(it, refs.durationMs) }
    } else null
    val introSeg = activeSegments?.intro
    val introEndMs = introSeg?.endMs
    val creditsSeg = activeSegments?.credits
    val hasNextEpisode = refs.request.episodeIndex in 0 until refs.request.episodes.lastIndex
    val segmentLandscape =
        LocalConfiguration.current.screenWidthDp >
            LocalConfiguration.current.screenHeightDp
    when {
        introSeg != null && introEndMs != null &&
            refs.positionMs >= introSeg.startMs && refs.positionMs < introEndMs -> {
            TextButton(
                onClick = {
                    refs.exactPhoneSeekTo(introEndMs, toleranceMs = 0L)
                    refs.positionMs = introEndMs
                    refs.gestureHint = "Intro skipped"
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
                    L10n.t("Skip Intro"),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        creditsSeg != null && hasNextEpisode &&
            refs.positionMs >= creditsSeg.startMs && !refs.playbackEnded -> {
            TextButton(
                onClick = { refs.navEpisode(1) },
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
                Text(L10n.t("Next Episode"),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun BoxScope.PlayerAutoNextOverlay(refs: PlayerRefs) {
    if (refs.autoNextCountdown >= 0 && !refs.inPip) {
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
                    stringResource(R.string.player_next_episode_in, refs.autoNextCountdown),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
                Row {
                    TextButton(onClick = { refs.autoNextCountdown = -1 }) {
                        Text(L10n.t("Cancel"))
                    }
                    TextButton(onClick = {
                        refs.autoNextCountdown = -1
                        refs.navEpisode(1)
                    }) { Text(stringResource(R.string.play_now)) }
                }
            }
        }
    }
}

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun BoxScope.PlayerErrorOverlay(refs: PlayerRefs) {
    refs.errorText?.let { msg ->
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(L10n.t(msg), color = Color.White)
            Spacer(Modifier.height(12.dp))
            Row {
                TextButton(onClick = {
                    // Manual retry earns a fresh bounded
                    // recovery budget on the current URL.
                    refs.recoveryAttempt = 0
                    refs.loadPlaybackUrl(
                        refs.activePlaybackUrl, refs.recoveryResumeMs(),
                    )
                }) { Text(L10n.t("Retry")) }
                TextButton(onClick = refs.exitPlayer) { Text(stringResource(R.string.back)) }
            }
        }
    }
}

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun BoxScope.PlayerLockedOverlay(refs: PlayerRefs) {
    if (refs.locked && !refs.inPip) {
        GlassIconButton(
            icon = Icons.Filled.Lock,
            contentDescription = L10n.t("Unlock controls"),
            onClick = { refs.locked = false; refs.showControls = true },
            modifier = Modifier
                .align(Alignment.CenterStart)
                .windowInsetsPadding(WindowInsets.displayCutout)
                .padding(12.dp),
            size = 52.dp,
            iconSize = 24.dp,
        )
    }
}

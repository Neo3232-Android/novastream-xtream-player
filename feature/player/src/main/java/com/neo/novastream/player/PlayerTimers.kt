package com.neo.novastream.player

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.media3.exoplayer.ExoPlayer
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.PlayRequest
import com.neo.novastream.data.PlaybackMediaCache
import kotlinx.coroutines.delay

/**
 * Player timers (structure batch): verbatim move from
 * PlayerScreen, composed at the exact same position with the
 * exact same remembered state objects. Zero behaviour change.
 */
@androidx.media3.common.util.UnstableApi
@Composable
fun PlayerTimers(
    showControlsState: MutableState<Boolean>,
    isPlayingState: MutableState<Boolean>,
    lockedState: MutableState<Boolean>,
    autoNextCountdownState: MutableIntState,
    sleepEndsAtState: MutableLongState,
    gestureHintState: MutableState<String?>,
    aspectToastState: MutableState<Pair<String, String>?>,
    context: Context,
    settings: AppSettings,
    player: ExoPlayer,
    onNextEpisodeRequest: () -> PlayRequest?,
    navEpisode: (Int) -> Unit,
) {
    var showControls by showControlsState
    val isPlaying by isPlayingState
    val locked by lockedState
    var autoNextCountdown by autoNextCountdownState
    var sleepEndsAt by sleepEndsAtState
    var gestureHint by gestureHintState
    var aspectToast by aspectToastState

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
}

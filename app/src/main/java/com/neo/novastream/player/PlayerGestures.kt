package com.neo.novastream.player

import android.media.AudioManager
import android.provider.Settings
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import com.neo.novastream.data.MediumLater
import androidx.compose.foundation.layout.BoxScope

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun BoxScope.PlayerGestureLayer(refs: PlayerRefs) {
    // Gesture layer
    if (!refs.inPip) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(refs.locked) {
                    detectTapGestures(
                        onTap = {
                            if (!refs.locked) {
                                refs.showControls = !refs.showControls
                                if (refs.showControls) {
                                    refs.controlsShownAtMs =
                                        android.os.SystemClock.uptimeMillis()
                                }
                            }
                        },
                        onDoubleTap = { offset ->
                            if (refs.locked || refs.isLive) return@detectTapGestures
                            // Middle dead-zone: double-tapping the
                            // center (where play/pause lives) only
                            // shows controls, never seeks/pauses.
                            if (offset.x > size.width * 0.35f &&
                                offset.x < size.width * 0.65f
                            ) {
                                refs.showControls = true
                                refs.controlsShownAtMs =
                                    android.os.SystemClock.uptimeMillis()
                                return@detectTapGestures
                            }
                            val onTv = refs.dlnaDevice != null || refs.castActive
                            if (offset.x < size.width / 2) {
                                refs.transportSeekBy(-10_000L)
                                refs.gestureHint =
                                    if (onTv) "-10s on TV" else "-10s"
                            } else {
                                refs.transportSeekBy(10_000L)
                                refs.gestureHint =
                                    if (onTv) "+10s on TV" else "+10s"
                            }
                        },
                    )
                }
                .pointerInput(refs.locked) {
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
                            val max = refs.audioManager.getStreamMaxVolume(
                                AudioManager.STREAM_MUSIC
                            ).coerceAtLeast(1)
                            volumeFloat = refs.audioManager.getStreamVolume(
                                AudioManager.STREAM_MUSIC
                            ).toFloat() / max
                        },
                        onDragEnd = { refs.swipeActive = false },
                        onDragCancel = { refs.swipeActive = false },
                        onVerticalDrag = { change, dragAmount ->
                            if (refs.locked) return@detectVerticalDragGestures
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
                                refs.swipeActive = true
                                refs.swipeKind = if (leftSide) "brightness"
                                    else "volume"
                            }
                            change.consume()
                            val fraction = -dragAmount /
                                size.height.toFloat()
                            val nextFraction: Float
                            if (leftSide) {
                                val window = refs.activity?.window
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
                                val max = refs.audioManager
                                    .getStreamMaxVolume(
                                        AudioManager.STREAM_MUSIC
                                    ).coerceAtLeast(1)
                                val next = (volumeFloat * max)
                                    .toInt().coerceIn(0, max)
                                if (next != refs.audioManager.getStreamVolume(
                                        AudioManager.STREAM_MUSIC
                                    )
                                ) {
                                    refs.audioManager.setStreamVolume(
                                        AudioManager.STREAM_MUSIC, next, 0
                                    )
                                }
                                nextFraction = volumeFloat
                            }
                            refs.swipeFraction = nextFraction
                            val step = (nextFraction * 10).toInt()
                            if (step != lastHapticStep) {
                                lastHapticStep = step
                                refs.haptics.performHapticFeedback(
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
                    if (!refs.settings.extraPlayerGestures) Modifier
                    else Modifier
                        .pointerInput(refs.locked, refs.isLive) {
                            var previousSpeed = 1f
                            var longPressed = false
                            detectTapGestures(
                                onPress = {
                                    longPressed = false
                                    try {
                                        tryAwaitRelease()
                                    } finally {
                                        if (longPressed) {
                                            refs.player.setPlaybackSpeed(
                                                MediumLater
                                                    .longPressSpeed(
                                                        false,
                                                        previousSpeed,
                                                    )
                                            )
                                            refs.speed = previousSpeed
                                            refs.gestureHint = null
                                        }
                                    }
                                },
                                onLongPress = {
                                    if (!refs.locked && !refs.isLive) {
                                        longPressed = true
                                        previousSpeed = refs.speed
                                        refs.player.setPlaybackSpeed(
                                            MediumLater.longPressSpeed(
                                                true, previousSpeed,
                                            )
                                        )
                                        refs.gestureHint = "2x"
                                        refs.haptics.performHapticFeedback(
                                            HapticFeedbackType.LongPress
                                        )
                                    }
                                },
                            )
                        }
                        .pointerInput(refs.locked, refs.isLive) {
                            var totalDrag = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { totalDrag = 0f },
                                onDragEnd = {
                                    if (!refs.locked && !refs.isLive) {
                                        val delta =
                                            MediumLater.swipeSeekDeltaMs(
                                                totalDrag,
                                                size.width.toFloat(),
                                            )
                                        if (delta != 0L) {
                                            refs.transportSeekBy(delta)
                                            refs.gestureHint =
                                                (if (delta > 0) "+"
                                                else "") +
                                                    "${delta / 1000}s"
                                        }
                                    }
                                    totalDrag = 0f
                                },
                                onDragCancel = { totalDrag = 0f },
                                onHorizontalDrag = { change, drag ->
                                    if (!refs.locked && !refs.isLive) {
                                        totalDrag += drag
                                        change.consume()
                                        val delta =
                                            MediumLater.swipeSeekDeltaMs(
                                                totalDrag,
                                                size.width.toFloat(),
                                            )
                                        refs.gestureHint =
                                            (if (delta >= 0) "+"
                                            else "") +
                                                "${delta / 1000}s"
                                    }
                                },
                            )
                        }
                        .pointerInput(refs.locked) {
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
                                    if (refs.locked ||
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
                                        refs.pinchZoom =
                                            MediumLater.pinchZoom(
                                                refs.pinchZoom,
                                                distance /
                                                    lastDistance,
                                            )
                                        refs.pinchPanX =
                                            MediumLater.pinchPan(
                                                refs.pinchPanX,
                                                centroid.x -
                                                    lastCentroid.x,
                                                size.width.toFloat(),
                                                refs.pinchZoom,
                                            )
                                        refs.pinchPanY =
                                            MediumLater.pinchPan(
                                                refs.pinchPanY,
                                                centroid.y -
                                                    lastCentroid.y,
                                                size.height.toFloat(),
                                                refs.pinchZoom,
                                            )
                                        if (refs.pinchZoom <= 1f) {
                                            refs.pinchPanX = 0f
                                            refs.pinchPanY = 0f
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
}

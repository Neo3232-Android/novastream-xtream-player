package com.neo.novastream.player

import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.SubtitleSearch
import com.neo.novastream.data.WatchTogether
import com.neo.novastream.data.WatchTogetherSession
import kotlinx.coroutines.delay

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerWatchTogetherSync(refs: PlayerRefs) {
    // ---- Watch Together sync (v1.2.63) ----
    // Host-authoritative, scheduled resume, pause-on-buffer, hard
    // seek only on >0.5s drift. NO playback-speed correction.
    val wtIdentity = remember(refs.request.url, refs.durationMs) {
        val episode = refs.request.episodes.getOrNull(refs.request.episodeIndex)
        val baseTitle = refs.request.seriesName.ifBlank {
            refs.request.title.substringBefore(" —")
        }
        WatchTogether.Identity(
            title = baseTitle,
            canonicalTitle = SubtitleSearch.cleanTitle(baseTitle),
            year = CatalogQuery.yearOf(
                StreamItem(
                    id = refs.request.itemId, name = baseTitle,
                    type = refs.request.type,
                    releaseDate = refs.request.seriesReleaseDate,
                )
            ),
            type = refs.request.type.name,
            season = episode?.season,
            episode = episode?.episodeNum,
            runtimeSecs = (refs.durationMs / 1000L).coerceAtLeast(0L),
            aliases = listOf(refs.request.title, baseTitle).distinct(),
        )
    }
    var wtSeq by remember { mutableLongStateOf(0L) }
    fun wtBroadcastState(scheduledResume: Boolean = false) {
        if (!WatchTogetherSession.active || !refs.wtSession.isHost) return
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
                positionMs = refs.player.currentPosition.coerceAtLeast(0L),
                playing = refs.player.isPlaying || scheduledResume,
                executeAtHostMs = if (scheduledResume) now + 1_500L else now,
                scheduledPauseAtHostMs =
                    refs.wtSession.scheduledPauseAtLocalMs,
                sentAtHostMs = now,
                seq = wtSeq,
            )
        )
    }
    // Host: periodic state + immediate state on play/pause.
    LaunchedEffect(refs.wtSession.code, refs.wtSession.isHost, refs.wtSession.connected) {
        if (!WatchTogetherSession.active || !refs.wtSession.isHost) {
            return@LaunchedEffect
        }
        while (true) {
            wtBroadcastState()
            delay(2_000)
        }
    }
    LaunchedEffect(refs.isPlaying) {
        if (WatchTogetherSession.active && refs.wtSession.isHost) {
            wtBroadcastState(scheduledResume = refs.isPlaying)
        }
    }
    // Guest: apply host state, auto-switching title/episode when
    // the host moves (resolved from this device's own catalog /
    // account; ambiguous matches never switch silently).
    var wtAppliedSeq by remember { mutableLongStateOf(-1L) }
    var wtSwitchAttempted by remember {
        mutableStateOf<Set<String>>(emptySet())
    }
    LaunchedEffect(refs.wtSession.lastHostState?.seq) {
        val host = refs.wtSession.lastHostState ?: return@LaunchedEffect
        if (!WatchTogetherSession.active || refs.wtSession.isHost) {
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
                refs.gestureHint = "Host moved — switching to match…"
                refs.player.pause()
                val switched = runCatching {
                    refs.onWatchTogetherSwitch(
                        identity, refs.request, hostPositionNow,
                    )
                }.getOrNull()
                // Host may have moved again while resolving: only
                // switch if this identity is still the latest.
                val latest = WatchTogetherSession.state.value
                    .lastHostState?.identity
                if (switched != null && latest != null &&
                    WatchTogether.identityKey(latest) == key &&
                    switched.url.isNotBlank() &&
                    switched.url != refs.activePlaybackUrl
                ) {
                    refs.onPlayRequest(switched)
                } else if (switched == null) {
                    refs.gestureHint = "Host moved to another title/episode " +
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
                guestPositionMs = refs.player.currentPosition,
                guestPlaying = refs.player.isPlaying,
                hostPositionMs = hostPositionNow,
                hostPlaying = host.playing,
            )
        ) {
            WatchTogether.SyncAction.PAUSE -> refs.player.pause()
            WatchTogether.SyncAction.HARD_SEEK -> {
                refs.exactPhoneSeekTo(hostPositionNow, toleranceMs = 0L)
            }
            WatchTogether.SyncAction.SCHEDULED_RESUME -> {
                // Pre-buffer paused at the future host position, then
                // start together at the scheduled moment.
                refs.player.pause()
                refs.exactPhoneSeekTo(
                    WatchTogether.scheduledSeekTarget(
                        hostPositionNow, waitMs,
                    ),
                    toleranceMs = 0L,
                )
                if (waitMs > 0) delay(waitMs)
                refs.player.play()
            }
            WatchTogether.SyncAction.NONE -> Unit
        }
    }
    // Buffering: guest tells room; host pauses room, then scheduled
    // resume for everyone when the guest is ready again.
    var wtWasBuffering by remember { mutableStateOf(false) }
    LaunchedEffect(refs.isBuffering, refs.wtSession.code) {
        if (!WatchTogetherSession.active || refs.wtSession.isHost) {
            return@LaunchedEffect
        }
        if (refs.isBuffering && !wtWasBuffering) {
            wtWasBuffering = true
            WatchTogetherSession.send(
                WatchTogether.Message(
                    kind = "buffering",
                    memberId = WatchTogetherSession.memberId,
                    memberName = "Guest",
                    sentAtHostMs = System.currentTimeMillis(),
                )
            )
        } else if (!refs.isBuffering && wtWasBuffering) {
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
    LaunchedEffect(refs.wtSession.scheduledPauseAtLocalMs) {
        val atMs = refs.wtSession.scheduledPauseAtLocalMs
        if (!WatchTogetherSession.active) return@LaunchedEffect
        // Set AND cancel both go out immediately, not on the
        // next 2s periodic state.
        if (refs.wtSession.isHost) wtBroadcastState()
        if (atMs <= 0L) return@LaunchedEffect
        val waitMs = atMs - System.currentTimeMillis()
        if (waitMs > 0) delay(waitMs)
        // Still the same schedule (not cancelled/replaced)?
        if (WatchTogetherSession.state.value
                .scheduledPauseAtLocalMs != atMs
        ) {
            return@LaunchedEffect
        }
        if (refs.player.isPlaying) refs.player.pause()
        refs.gestureHint = "Watch Together: scheduled pause"
        if (refs.wtSession.isHost) {
            WatchTogetherSession.setScheduledPause(0L)
            wtBroadcastState()
        }
    }
    var wtHostPausedForBuffer by remember { mutableStateOf(false) }
    LaunchedEffect(refs.wtSession.roomPausedForBuffering) {
        if (!WatchTogetherSession.active || !refs.wtSession.isHost) {
            return@LaunchedEffect
        }
        if (refs.wtSession.roomPausedForBuffering && refs.player.isPlaying) {
            wtHostPausedForBuffer = true
            refs.player.pause()
            refs.gestureHint = "Watch Together: paused, a member is buffering"
            wtBroadcastState()
        } else if (!refs.wtSession.roomPausedForBuffering &&
            wtHostPausedForBuffer
        ) {
            wtHostPausedForBuffer = false
            wtBroadcastState(scheduledResume = true)
            delay(1_500)
            refs.player.play()
        }
    }
}

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerWatchTogetherSheetHost(refs: PlayerRefs) {
    if (refs.showWatchTogether) {
        WatchTogetherSheet(
            onDismiss = { refs.showWatchTogether = false },
            onRoomCreated = { code -> refs.gestureHint = "Room $code created" },
        )
    }
}

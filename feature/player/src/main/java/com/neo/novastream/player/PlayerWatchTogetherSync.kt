package com.neo.novastream.player

import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import com.neo.novastream.data.CanonicalId
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.SubtitleSearch
import com.neo.novastream.data.WatchTogether
import com.neo.novastream.data.WatchTogetherSession
import kotlinx.coroutines.delay

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PlayerWatchTogetherSync(refs: PlayerRefs) {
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
            // Audit2 #32: broadcast IMDb so guests match the
            // exact title, not a same-name remake.
            imdbId = CanonicalId.imdbId(refs.request.canonicalId)
                ?: "",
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
    // Audit2 #32: guest manual pause + drift-seek guard.
    var wtGuestManualPause by remember(refs.request.url) {
        mutableStateOf(false)
    }
    var wtPrevHostPlaying by remember(refs.request.url) {
        mutableStateOf(false)
    }
    var wtLastHardSeekAt by remember(refs.request.url) {
        mutableLongStateOf(0L)
    }
    var wtSeekTimes by remember(refs.request.url) {
        mutableStateOf<List<Long>>(emptyList())
    }
    var wtAcceptedOffsetMs by remember(refs.request.url) {
        mutableLongStateOf(0L)
    }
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
        // Guest pressed pause while host plays: respect it
        // until guest plays or host pauses+plays (audit2 #32).
        if (!host.playing) {
            wtGuestManualPause = false
            wtAcceptedOffsetMs = 0L
            wtSeekTimes = emptyList()
        } else if (refs.player.playWhenReady) {
            wtGuestManualPause = false
        } else if (wtPrevHostPlaying && !refs.isBuffering &&
            refs.wtSession.scheduledPauseAtLocalMs == 0L &&
            !refs.wtSession.roomPausedForBuffering
        ) {
            wtGuestManualPause = true
        }
        wtPrevHostPlaying = host.playing
        if (wtGuestManualPause && host.playing) {
            return@LaunchedEffect
        }
        val adjustedHostPosition =
            hostPositionNow + wtAcceptedOffsetMs
        when (
            WatchTogether.syncDecision(
                guestPositionMs = refs.player.currentPosition,
                guestPlaying = refs.player.isPlaying,
                hostPositionMs = adjustedHostPosition,
                hostPlaying = host.playing,
            )
        ) {
            WatchTogether.SyncAction.PAUSE -> refs.player.pause()
            WatchTogether.SyncAction.HARD_SEEK -> {
                val nowMs = System.currentTimeMillis()
                // Cooldown + constant-offset acceptance: never
                // seek-loop, never speed-correct (Mohammed).
                if (nowMs - wtLastHardSeekAt >= 10_000L) {
                    wtLastHardSeekAt = nowMs
                    wtSeekTimes = (wtSeekTimes + nowMs)
                        .filter { nowMs - it <= 60_000L }
                    if (wtSeekTimes.size >= 3) {
                        wtAcceptedOffsetMs =
                            refs.player.currentPosition -
                            hostPositionNow
                        wtSeekTimes = emptyList()
                    } else {
                        refs.exactPhoneSeekTo(
                            adjustedHostPosition, toleranceMs = 0L,
                        )
                    }
                }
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
    // Buffering (audit C): BOTH roles report local buffering
    // through noteLocalBuffering — a buffering host pauses the
    // room exactly like a buffering guest (previously only
    // guests signalled and guests played ahead of a buffering
    // host until the next state hard-seeked them back).
    // Transition-only inside the session, so reporting every
    // change is safe. Resume stays host-authoritative via the
    // roomPausedForBuffering effect below / host state.
    LaunchedEffect(refs.isBuffering, refs.wtSession.code) {
        if (!WatchTogetherSession.active) return@LaunchedEffect
        WatchTogetherSession.noteLocalBuffering(refs.isBuffering)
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
        // playWhenReady, not isPlaying: a buffering host is
        // not "playing" yet must still pause the room and
        // scheduled-resume it; an intentionally paused host
        // (playWhenReady false) is never force-resumed when a
        // member finishes buffering.
        if (refs.wtSession.roomPausedForBuffering &&
            refs.player.playWhenReady
        ) {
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

/**
 * Sheet host + session persistence/invite wiring (audit C),
 * exact sheet design untouched: the sheet itself is unchanged,
 * this host owns storage around it.
 *
 * Persistence: the active room (code/role/name only — never a
 * signing key, see WatchTogether.PersistedSession) is stored
 * in private SharedPreferences and restored once when the
 * player is entered after process death, so a guest rejoins
 * the same room and a host re-creates it. Leaving the room
 * clears storage; an expired/legacy record never restores.
 *
 * Invite: creating a room copies the shareable invite text
 * (title + grouped code + deep link) so it can be pasted
 * anywhere; the sheet's tap-to-copy code card is unchanged.
 * Pasting an invite joins via
 * AppViewModel.joinWatchTogetherInvite / WatchTogether
 * .parseInvite.
 */
@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PlayerWatchTogetherSheetHost(refs: PlayerRefs) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val session by WatchTogetherSession.state.collectAsState()
    val prefs = remember(context) {
        context.getSharedPreferences(
            "watch_together", android.content.Context.MODE_PRIVATE,
        )
    }
    var restoreDone by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!WatchTogetherSession.active) {
            val persisted = prefs.getString("persisted_session", null)
                ?.let { WatchTogether.decodePersistedSession(it) }
            if (persisted != null) {
                WatchTogetherSession.start(
                    code = persisted.code,
                    isHost = persisted.isHost,
                    memberName = persisted.memberName.ifBlank {
                        if (persisted.isHost) "Host" else "Guest"
                    },
                )
                refs.gestureHint =
                    "Watch Together: rejoined room " +
                        persisted.code
            } else {
                prefs.edit().remove("persisted_session").apply()
            }
        }
        restoreDone = true
    }
    LaunchedEffect(
        restoreDone, session.code, session.isHost,
        WatchTogetherSession.active,
    ) {
        if (!restoreDone) return@LaunchedEffect
        if (WatchTogetherSession.active &&
            WatchTogether.isJoinableRoomCode(session.code)
        ) {
            prefs.edit().putString(
                "persisted_session",
                WatchTogether.encodePersistedSession(
                    WatchTogether.PersistedSession(
                        code = session.code,
                        isHost = session.isHost,
                        memberName = session.members[
                            WatchTogetherSession.memberId
                        ].orEmpty(),
                        savedAtMs = System.currentTimeMillis(),
                    ),
                ),
            ).apply()
        } else if (!WatchTogetherSession.active) {
            prefs.edit().remove("persisted_session").apply()
        }
    }
    if (refs.showWatchTogether) {
        WatchTogetherSheet(
            onDismiss = { refs.showWatchTogether = false },
            onRoomCreated = { code ->
                clipboard.setText(
                    AnnotatedString(
                        WatchTogether.inviteText(
                            code, refs.request.title,
                        ),
                    ),
                )
                refs.gestureHint =
                    "Room $code created — invite copied"
            },
        )
    }
}

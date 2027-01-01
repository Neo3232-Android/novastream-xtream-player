package com.neo.novastream.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

// Session state, extracted verbatim from WatchTogether.kt
// (audit J). Same package.
/** Session state that survives Home -> player navigation. */
object WatchTogetherSession {
    data class State(
        val code: String = "",
        val isHost: Boolean = false,
        val connected: Boolean = false,
        val status: String = "",
        val members: Map<String, String> = emptyMap(),
        val hostIdentity: WatchTogether.Identity? = null,
        val lastHostState: WatchTogether.Message? = null,
        val chat: List<String> = emptyList(),
        val bufferingMembers: Set<String> = emptySet(),
        val roomPausedForBuffering: Boolean = false,
        // Scheduled room pause, in THIS device's clock (host:
        // set locally; guest: host time converted with the
        // shared-clock offset from the state message).
        // 0 = none. The player pauses when it passes.
        val scheduledPauseAtLocalMs: Long = 0L,
        // Audit C clock sync (guest): multi-sample host-minus-
        // guest offset + best RTT. clockSamples == 0 means no
        // pong yet (legacy host): lastHostState timestamps
        // are then raw host clock and the player keeps its
        // legacy single-sample math. Once samples exist,
        // lastHostState timestamps are normalized to THIS
        // device's clock (sentAt = receive instant), so the
        // player's offset math yields ~0 and execute times
        // are transit-bias-free.
        val clockOffsetMs: Long = 0L,
        val clockRttMs: Long = 0L,
        val clockSamples: Int = 0,
        // Audit C: the HOST is buffering (room paused for it,
        // exactly like a buffering guest).
        val hostBuffering: Boolean = false,
        // A pre-hardening 8-char code was rejected (legacy
        // drop); UI shows the old-version message.
        val legacyRoomCode: Boolean = false,
        // Host chain started from the invite fingerprint
        // (or we are host). False = bare-code first-claim.
        val hostVerified: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    var client: WatchTogetherClient? = null
        private set
    val memberId: String =
        "m" + java.util.UUID.randomUUID().toString().take(12)

    // One signing keypair per process, matching memberId's lifetime:
    // leaving and rejoining a room keeps the same pinned identity,
    // while an app restart is a new member (and, for a host, a new
    // room — guests must rejoin to pin the new host).
    private val signingKeyPair by lazy {
        WatchTogether.newSigningKeyPair()
    }

    private val lock = Any()
    private var guard: WatchTogetherRoomGuard? = null
    private var ownIsHost = false
    private var ownMemberName = ""
    private var lastOutboundSeq = 0L
    private val sessionScope =
        kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() +
                kotlinx.coroutines.Dispatchers.Default,
        )
    private var bufferingTimeoutJob: kotlinx.coroutines.Job? = null
    // Audit C clock sync + local buffering (guarded by lock).
    private val clockEstimator = WatchTogether.ClockEstimator()
    private var clockPingJob: kotlinx.coroutines.Job? = null
    private val outstandingPings = HashMap<Long, Long>()
    private val lastPongAtByMember = HashMap<String, Long>()
    private var localBuffering = false
    // Audit2 #31: per-member buffering start + last-seen, so
    // the 30s timeout is per member (host state every 2s no
    // longer re-arms it forever) and silent members expire.
    private val bufferingSinceByMember = HashMap<String, Long>()
    private val lastSeenByMember = HashMap<String, Long>()
    private var hostMemberId: String? = null
    private var expectedHostFingerprint: String = ""
    private var electionJob: kotlinx.coroutines.Job? = null

    /** Fingerprint guests pin from our invite link. */
    fun ownHostFingerprint(): String =
        WatchTogether.hostFingerprint(
            WatchTogether.senderKeyOf(signingKeyPair),
        )

    /** Fingerprint to put in a share invite for the current
     *  room: ours as host, the expected host's as guest. */
    fun inviteHostFingerprint(): String = synchronized(lock) {
        if (ownIsHost) ownHostFingerprint()
        else expectedHostFingerprint
    }
    private var memberExpiryJob: kotlinx.coroutines.Job? = null
    // Audit2 #32: stamp+enqueue atomically to one FIFO thread
    // so wire order always matches seq order.
    private val publishExecutor =
        java.util.concurrent.Executors.newSingleThreadExecutor {
            runnable ->
            Thread(runnable, "wt-publish").apply { isDaemon = true }
        }

    /** Schedule clearing members buffering >30s. Lock held. */
    private fun scheduleBufferingTimeoutLocked() {
        bufferingTimeoutJob?.cancel()
        val earliest = bufferingSinceByMember.values.minOrNull()
            ?: return
        val waitMs = (earliest + 30_000L -
            System.currentTimeMillis()).coerceAtLeast(0L)
        bufferingTimeoutJob = sessionScope.launch {
            delay(waitMs)
            synchronized(lock) {
                val now = System.currentTimeMillis()
                val expired = bufferingSinceByMember.entries
                    .filter { now - it.value >= 30_000L }
                    .map { it.key }
                if (expired.isNotEmpty()) {
                    expired.forEach {
                        bufferingSinceByMember.remove(it)
                    }
                    val remaining =
                        _state.value.bufferingMembers - expired.toSet()
                    _state.value = _state.value.copy(
                        bufferingMembers = remaining,
                        roomPausedForBuffering =
                            remaining.isNotEmpty(),
                        hostBuffering =
                            _state.value.hostBuffering &&
                            hostMemberId !in expired,
                    )
                    if (memberId in expired) localBuffering = false
                }
                scheduleBufferingTimeoutLocked()
            }
        }
    }

    /** Sync bufferingSince with the state set. Lock held. */
    private fun syncBufferingSinceLocked() {
        val now = System.currentTimeMillis()
        val current = _state.value.bufferingMembers
        bufferingSinceByMember.keys.retainAll(current)
        current.forEach {
            bufferingSinceByMember.putIfAbsent(it, now)
        }
        scheduleBufferingTimeoutLocked()
    }

    /** Expire members silent >90s (audit2 #31). */
    private fun ensureMemberExpiryLoop() {
        if (memberExpiryJob?.isActive == true) return
        memberExpiryJob = sessionScope.launch {
            while (isActive) {
                delay(15_000L)
                synchronized(lock) {
                    if (client == null) return@synchronized
                    val now = System.currentTimeMillis()
                    val expired = lastSeenByMember.entries
                        .filter {
                            it.key != memberId &&
                                now - it.value > 90_000L
                        }.map { it.key }
                    if (expired.isEmpty()) return@synchronized
                    val roomGuard = guard
                    var promoted = false
                    var hostExpired = false
                    expired.forEach { id ->
                        lastSeenByMember.remove(id)
                        bufferingSinceByMember.remove(id)
                        roomGuard?.forget(id)
                        if (id == hostMemberId && !ownIsHost) {
                            hostExpired = true
                        }
                    }
                    var members = _state.value.members - expired.toSet()
                    val buffering =
                        _state.value.bufferingMembers - expired.toSet()
                    if (hostExpired && roomGuard != null) {
                        val elected = roomGuard
                            .electSuccessorAmongKnown(members.keys)
                        if (elected == memberId) {
                            promoted = true
                            ownIsHost = true
                            roomGuard.becomeHost()
                            hostMemberId = memberId
                            clockPingJob?.cancel()
                            clockEstimator.clear()
                            outstandingPings.clear()
                        } else if (elected != null) {
                            roomGuard.repinHost(elected)
                            hostMemberId = elected
                            clockEstimator.clear()
                            outstandingPings.clear()
                        }
                    }
                    _state.value = _state.value.copy(
                        members = members,
                        bufferingMembers = buffering,
                        roomPausedForBuffering =
                            buffering.isNotEmpty(),
                        isHost = promoted || _state.value.isHost,
                        status = if (promoted) {
                            "You are now the host"
                        } else {
                            _state.value.status
                        },
                        hostBuffering = if (hostExpired) {
                            false
                        } else {
                            _state.value.hostBuffering
                        },
                    )
                    syncBufferingSinceLocked()
                    // Announce the new term so guests who
                    // expired/elected differently converge
                    // on this host instead of splitting.
                    if (promoted) sendHello()
                }
            }
        }
    }

    /**
     * Host left without (yet) a handover reaching us:
     * wait a grace window for the signed handover before
     * electing, so message ordering across the two
     * transports cannot split the room into a handover
     * host and an elected host (v1.2.399). Lock held.
     */
    private fun scheduleElectionLocked(departedHostId: String) {
        electionJob?.cancel()
        electionJob = sessionScope.launch {
            delay(ELECTION_GRACE_MS)
            synchronized(lock) {
                val roomGuard = guard ?: return@synchronized
                if (client == null || ownIsHost ||
                    hostMemberId != departedHostId
                ) {
                    return@synchronized
                }
                val remaining =
                    (_state.value.members.keys - departedHostId) +
                        memberId
                val elected =
                    roomGuard.electSuccessorAmongKnown(remaining)
                        ?: return@synchronized
                val promoted = elected == memberId
                if (promoted) {
                    ownIsHost = true
                    roomGuard.becomeHost()
                    hostMemberId = memberId
                    clockPingJob?.cancel()
                } else {
                    roomGuard.repinHost(elected)
                    hostMemberId = elected
                }
                clockEstimator.clear()
                outstandingPings.clear()
                _state.value = _state.value.copy(
                    isHost = promoted,
                    status = if (promoted) {
                        "You are now the host"
                    } else {
                        "Host changed"
                    },
                    clockSamples = 0,
                    hostBuffering = false,
                )
                if (promoted) sendHello()
            }
            ensureClockPingLoop()
        }
    }

    fun start(
        code: String,
        isHost: Boolean,
        memberName: String,
        expectedHostFingerprint: String = "",
    ) {
        synchronized(lock) {
            stopLocked()
            if (!WatchTogether.isJoinableRoomCode(code)) {
                val legacy = WatchTogether.isLegacyRoomCode(code)
                _state.value = State(
                    code = code.trim(),
                    isHost = isHost,
                    status = if (legacy) {
                        "That room code is from an old version " +
                            "— ask the host to create a new room"
                    } else {
                        "Invalid room code — check it and " +
                            "try again"
                    },
                    legacyRoomCode = legacy,
                )
                return
            }
            ownIsHost = isHost
            ownMemberName = WatchTogether.cleanText(
                memberName, WatchTogether.MAX_MEMBER_NAME_CHARS,
            )
            this.expectedHostFingerprint =
                if (WatchTogether.isHostFingerprint(
                        expectedHostFingerprint,
                    )
                ) {
                    expectedHostFingerprint
                } else {
                    ""
                }
            guard = WatchTogetherRoomGuard(
                selfIsHost = isHost,
                selfMemberId = memberId,
                roomCode = code,
                expectedHostFingerprint =
                    this.expectedHostFingerprint,
            )
            _state.value = State(
                code = code.trim(), isHost = isHost,
                hostVerified = isHost,
                status = "Connecting…",
                members = mapOf(
                    memberId to ownMemberName.ifBlank {
                        if (isHost) "Host" else "Guest"
                    },
                ),
            )
            val created = WatchTogetherClient(
                code = code.trim(),
                memberId = memberId,
                onMessage = { message -> onRemoteMessage(message) },
                onStatus = { status -> onClientStatus(status) },
                signingKeyPair = signingKeyPair,
            )
            client = created
            created.connect()
        }
    }

    private fun onClientStatus(status: String) {
        val connected = status.startsWith("Connected")
        synchronized(lock) {
            if (client == null) return
            _state.value = _state.value.copy(
                status = status,
                connected = connected,
            )
        }
        // Hello on every (re)connect: establishes/refreshes our pin
        // (memberId + signing key + host claim) with the room.
        if (connected) {
            sendHello()
            ensureClockPingLoop()
            synchronized(lock) { ensureMemberExpiryLoop() }
        }
    }

    /**
     * Guest clock sync (audit C): ping the host for NTP-style
     * samples — a quick burst of four so the estimate exists
     * before the first scheduled resume, then every 4s to
     * track drift. Hosts never ping (their clock IS the room
     * clock); a legacy host simply never pongs and the guest
     * keeps the legacy single-sample offset. Pings only go
     * out while connected, so a queued stale ping can never
     * produce a bogus sample after a reconnect.
     */
    private fun ensureClockPingLoop() {
        synchronized(lock) {
            if (ownIsHost || client == null ||
                clockPingJob?.isActive == true
            ) {
                return
            }
            clockPingJob = sessionScope.launch {
                var sent = 0
                while (isActive) {
                    val pingId: Long? = synchronized(lock) {
                        when {
                            client == null || ownIsHost -> null
                            !_state.value.connected -> -1L
                            else -> {
                                val now =
                                    System.currentTimeMillis()
                                val id = maxOf(
                                    now,
                                    (outstandingPings.keys
                                        .maxOrNull() ?: 0L) + 1L,
                                )
                                outstandingPings[id] = now
                                // Bound + expire: a pong for
                                // an unknown/old ping is
                                // dropped in onRemoteMessage.
                                outstandingPings.entries
                                    .removeAll {
                                        now - it.value > 10_000L
                                    }
                                while (outstandingPings.size > 16) {
                                    outstandingPings.remove(
                                        outstandingPings.keys
                                            .minOrNull(),
                                    )
                                }
                                id
                            }
                        }
                    }
                    when {
                        pingId == null -> break
                        pingId < 0L -> delay(1_000L)
                        else -> {
                            val t0 = synchronized(lock) {
                                outstandingPings[pingId]
                            } ?: System.currentTimeMillis()
                            send(
                                WatchTogether.Message(
                                    kind = "ping",
                                    memberId = memberId,
                                    pingId = pingId,
                                    clientSentAtMs = t0,
                                    sentAtHostMs = t0,
                                )
                            )
                            sent++
                            delay(if (sent < 4) 500L else 4_000L)
                        }
                    }
                }
            }
        }
    }

    /**
     * Local player buffering changed (audit C). Host and
     * guest alike: the room pauses while ANY member buffers,
     * host included — previously only guests signalled, and
     * a buffering host left guests playing ahead until the
     * next state hard-seeked them back. Transition-only, so
     * callers may report every buffering-state change.
     * Resume stays host-authoritative: when the last
     * buffering member is ready, the host's scheduled-resume
     * state restarts everyone together (no speed correction).
     */
    fun noteLocalBuffering(buffering: Boolean) {
        val changed = synchronized(lock) {
            if (client == null || localBuffering == buffering) {
                false
            } else {
                localBuffering = buffering
                val members = if (buffering) {
                    _state.value.bufferingMembers + memberId
                } else {
                    _state.value.bufferingMembers - memberId
                }
                _state.value = _state.value.copy(
                    bufferingMembers = members,
                    roomPausedForBuffering = members.isNotEmpty(),
                    hostBuffering = if (ownIsHost) {
                        buffering
                    } else {
                        _state.value.hostBuffering
                    },
                )
                syncBufferingSinceLocked()
                true
            }
        }
        if (!changed) return
        val host = synchronized(lock) { ownIsHost }
        send(
            WatchTogether.Message(
                kind = if (buffering) "buffering" else "ready",
                memberId = memberId,
                memberName = if (host) "Host" else "Guest",
                isHost = host,
                buffering = buffering,
                sentAtHostMs = System.currentTimeMillis(),
            )
        )
    }

    private fun sendHello() {
        val name: String
        val host: Boolean
        synchronized(lock) {
            if (client == null) return
            name = ownMemberName
            host = ownIsHost
        }
        send(
            WatchTogether.Message(
                kind = "hello", memberId = memberId,
                memberName = name, isHost = host,
                sentAtHostMs = System.currentTimeMillis(),
            )
        )
    }

    private fun onRemoteMessage(raw: WatchTogether.Message) {
        var replyHello = false
        var acceptedHostChanged = false
        var pongToSend: WatchTogether.Message? = null
        val receivedAtMs = System.currentTimeMillis()
        synchronized(lock) {
            val roomGuard = guard ?: return
            // Host pinning, member pinning, replay, rate and member
            // caps all live in the guard; only accepted, normalized
            // messages may touch session state.
            val accepted = roomGuard.accept(raw) ?: return
            acceptedHostChanged = accepted.hostChanged
            val message = accepted.message
            if (message.kind == "leave") {
                roomGuard.forget(message.memberId)
                lastSeenByMember.remove(message.memberId)
                bufferingSinceByMember.remove(message.memberId)
            } else {
                lastSeenByMember[message.memberId] = receivedAtMs
            }
            if (message.isHost &&
                (message.kind == "hello" || message.kind == "state")
            ) {
                hostMemberId = message.memberId
            }
            if (message.kind == "handover" &&
                message.successorMemberId.isNotBlank()
            ) {
                hostMemberId = message.successorMemberId
                electionJob?.cancel()
            }
            if (accepted.hostChanged) {
                // Elected successor converged the room; if we
                // were the losing host, step down and follow.
                electionJob?.cancel()
                ownIsHost = false
                hostMemberId = message.memberId
                clockEstimator.clear()
                outstandingPings.clear()
            }
            val current = _state.value
            fun withMember(
                members: Map<String, String>,
            ): Map<String, String> =
                if (message.memberId in members ||
                    members.size < WatchTogether.MAX_MEMBERS ||
                    message.isHost
                ) {
                    members + (message.memberId to message.memberName)
                } else {
                    members
                }
            // Audit C clock estimate at receipt: host-state
            // timestamps are normalized to this device's clock
            // when samples exist (see State.clockSamples).
            val clockEstimate = if (ownIsHost) {
                null
            } else {
                clockEstimator.estimate(receivedAtMs)
            }
            fun hostToLocalMs(hostMs: Long): Long =
                if (hostMs <= 0L || clockEstimate == null) {
                    hostMs
                } else {
                    hostMs - clockEstimate.offsetMs
                }
            // A buffering host pauses the room exactly like a
            // buffering guest: synthesize a paused host state
            // (seq+1 so the player's state effect reruns; the
            // host's next real state carries a larger epoch
            // seq) instead of leaving guests playing ahead.
            fun pausedForHostBuffering(
                base: State,
            ): WatchTogether.Message? {
                val last = base.lastHostState ?: return null
                if (!last.playing) return null
                return last.copy(
                    playing = false,
                    buffering = true,
                    seq = last.seq + 1L,
                    sentAtHostMs = receivedAtMs,
                    executeAtHostMs = receivedAtMs,
                )
            }
            _state.value = when (message.kind) {
                "ping" -> {
                    // Host answers clock pings, throttled per
                    // member so a ping flood cannot amplify.
                    val lastPong =
                        lastPongAtByMember[message.memberId] ?: 0L
                    if (ownIsHost &&
                        receivedAtMs - lastPong >= 250L
                    ) {
                        lastPongAtByMember[message.memberId] =
                            receivedAtMs
                        pongToSend = WatchTogether.Message(
                            kind = "pong",
                            memberId = memberId,
                            memberName = "Host",
                            isHost = true,
                            pingId = message.pingId,
                            clientSentAtMs =
                                message.clientSentAtMs,
                            hostReceivedAtMs = receivedAtMs,
                            sentAtHostMs =
                                System.currentTimeMillis(),
                        )
                    }
                    current
                }
                "pong" -> {
                    // Only our own outstanding ping counts; the
                    // guard already proved this is the pinned
                    // host, signed.
                    val t0 = outstandingPings.remove(message.pingId)
                    if (t0 != null &&
                        t0 == message.clientSentAtMs
                    ) {
                        clockEstimator.addSample(
                            t0GuestSendMs = t0,
                            t1HostReceiveMs =
                                message.hostReceivedAtMs,
                            t2HostSendMs = message.sentAtHostMs,
                            t3GuestReceiveMs = receivedAtMs,
                        )
                    }
                    val estimate =
                        clockEstimator.estimate(receivedAtMs)
                    current.copy(
                        clockOffsetMs = estimate?.offsetMs ?: 0L,
                        clockRttMs = estimate?.rttMs ?: 0L,
                        clockSamples = estimate?.samples ?: 0,
                    )
                }
                "hello" -> current.copy(
                    members = withMember(current.members),
                    hostIdentity = message.identity
                        ?: current.hostIdentity,
                    isHost = if (accepted.hostChanged) {
                        false
                    } else {
                        current.isHost
                    },
                    status = if (accepted.hostChanged) {
                        "Host changed"
                    } else {
                        current.status
                    },
                    clockSamples = if (accepted.hostChanged) {
                        0
                    } else {
                        current.clockSamples
                    },
                    hostBuffering = if (accepted.hostChanged) {
                        false
                    } else {
                        current.hostBuffering
                    },
                )
                "state" -> {
                    // Host buffering rides every state: add or
                    // clear the host in the buffering set even
                    // if the explicit buffering message was
                    // lost, and never let a buffering host
                    // claim the room is playing.
                    val hostId = message.memberId
                    val bufferingMembers = when {
                        message.buffering ->
                            current.bufferingMembers + hostId
                        else -> current.bufferingMembers - hostId
                    }
                    val normalized = if (clockEstimate == null) {
                        message
                    } else {
                        message.copy(
                            // sentAt = receive instant so the
                            // player's legacy offset math
                            // (sentAt - now) yields ~0 and its
                            // execute time is the true local
                            // execute time, transit-bias-free.
                            sentAtHostMs = receivedAtMs,
                            executeAtHostMs =
                                hostToLocalMs(message.executeAtHostMs),
                            scheduledPauseAtHostMs = hostToLocalMs(
                                message.scheduledPauseAtHostMs,
                            ),
                        )
                    }
                    current.copy(
                        hostIdentity = message.identity
                            ?: current.hostIdentity,
                        lastHostState = normalized.copy(
                            playing = normalized.playing &&
                                !message.buffering,
                        ),
                        members = withMember(current.members),
                        bufferingMembers = bufferingMembers,
                        roomPausedForBuffering =
                            bufferingMembers.isNotEmpty(),
                        hostBuffering = message.buffering,
                        clockOffsetMs =
                            clockEstimate?.offsetMs ?: 0L,
                        clockRttMs = clockEstimate?.rttMs ?: 0L,
                        clockSamples = clockEstimate?.samples ?: 0,
                        scheduledPauseAtLocalMs =
                            if (message.scheduledPauseAtHostMs > 0) {
                                if (clockEstimate != null) {
                                    hostToLocalMs(
                                        message
                                            .scheduledPauseAtHostMs,
                                    )
                                } else {
                                    // Legacy host, no samples:
                                    // single-sample conversion
                                    // as before.
                                    message.scheduledPauseAtHostMs -
                                        (message.sentAtHostMs -
                                            receivedAtMs)
                                }
                            } else {
                                0L
                            },
                    )
                }
                "buffering" -> {
                    val buffering =
                        if (message.memberId in
                            current.bufferingMembers ||
                            current.bufferingMembers.size <
                            WatchTogether.MAX_MEMBERS
                        ) {
                            current.bufferingMembers + message.memberId
                        } else {
                            current.bufferingMembers
                        }
                    val hostBuffering = message.isHost &&
                        !ownIsHost
                    current.copy(
                        bufferingMembers = buffering,
                        roomPausedForBuffering = buffering.isNotEmpty(),
                        hostBuffering = hostBuffering ||
                            current.hostBuffering,
                        lastHostState = if (hostBuffering) {
                            pausedForHostBuffering(current)
                                ?: current.lastHostState
                        } else {
                            current.lastHostState
                        },
                    )
                }
                "ready" -> {
                    val buffering =
                        current.bufferingMembers - message.memberId
                    current.copy(
                        bufferingMembers = buffering,
                        roomPausedForBuffering = buffering.isNotEmpty(),
                        hostBuffering = if (message.isHost) {
                            false
                        } else {
                            current.hostBuffering
                        },
                    )
                }
                "chat", "reaction" -> current.copy(
                    chat = (current.chat +
                        "${message.memberName}: ${message.text}")
                        .takeLast(50),
                )
                "handover" -> {
                    val promoted = message.successorMemberId == memberId
                    if (promoted) {
                        ownIsHost = true
                        // Our clock is the room clock now.
                        clockPingJob?.cancel()
                        clockEstimator.clear()
                        outstandingPings.clear()
                    }
                    current.copy(
                        isHost = promoted || current.isHost,
                        status = if (promoted) {
                            "You are now the host"
                        } else {
                            "Host changed"
                        },
                        clockSamples = if (promoted) {
                            0
                        } else {
                            current.clockSamples
                        },
                        hostBuffering = if (promoted) {
                            false
                        } else {
                            current.hostBuffering
                        },
                    )
                }
                "leave" -> {
                    val buffering =
                        current.bufferingMembers - message.memberId
                    // Host left: grace window for a handover
                    // still in flight, then deterministic
                    // election among pinned members only.
                    val wasHost = message.isHost && !ownIsHost
                    if (wasHost) {
                        scheduleElectionLocked(message.memberId)
                    }
                    current.copy(
                        members = current.members - message.memberId,
                        bufferingMembers = buffering,
                        roomPausedForBuffering = buffering.isNotEmpty(),
                        status = if (wasHost) {
                            "Host left — choosing a new host…"
                        } else {
                            current.status
                        },
                        hostBuffering = if (wasHost) {
                            false
                        } else {
                            current.hostBuffering
                        },
                        clockSamples = if (wasHost) {
                            0
                        } else {
                            current.clockSamples
                        },
                    )
                }
                else -> current
            }
            // Host answers a new guest's hello with its own hello so
            // the guest can pin the host immediately (the host's
            // original hello predates the guest joining). A guest
            // that just pinned the host re-hellos once so the host
            // learns/pins the guest even if their first hello was
            // sent while the host was disconnected. Both terminate:
            // replies are not from new members / do not re-establish.
            // Per-member timeout (audit2 #31): only newly
            // buffering members start a clock; routine host
            // state does not re-arm existing ones.
            _state.value = _state.value.copy(
                hostVerified = roomGuard.hostChainVerified,
            )
            syncBufferingSinceLocked()
            replyHello =
                (ownIsHost && message.kind == "hello" &&
                    accepted.isNewMember) ||
                    (!ownIsHost && accepted.establishedHost) ||
                    (ownIsHost && (message.kind == "handover" ||
                        message.kind == "leave"))
        }
        if (replyHello) sendHello()
        if (acceptedHostChanged) ensureClockPingLoop()
        pongToSend?.let { send(it) }
    }

    fun send(message: WatchTogether.Message) {
        synchronized(lock) {
            val stamped = run {
            // One monotonic sequence for everything this member
            // sends (replay protection at receivers), regardless of
            // which UI surface produced the message.
            val now = System.currentTimeMillis()
            val seq = maxOf(now, lastOutboundSeq + 1, message.seq)
            lastOutboundSeq = seq
            message.copy(
                seq = seq,
                sentAtHostMs = if (message.sentAtHostMs > 0) {
                    message.sentAtHostMs
                } else {
                    now
                },
                // Audit C: host state always carries the
                // host's buffering truth and never claims the
                // room is playing while the host buffers,
                // whatever the caller computed.
                buffering = if (ownIsHost &&
                    message.kind == "state"
                ) {
                    localBuffering
                } else {
                    message.buffering
                },
                playing = message.playing &&
                    !(ownIsHost && message.kind == "state" &&
                        localBuffering),
                // Term only on hello/handover and only after
                // an election (term 1 stays off the wire so
                // old clients still verify the original host).
                hostTerm = when {
                    message.kind == "handover" && ownIsHost ->
                        (guard?.currentHostTerm ?: 1L) + 1L
                    message.kind == "hello" && ownIsHost &&
                        (guard?.currentHostTerm ?: 1L) > 1L ->
                        guard?.currentHostTerm ?: 0L
                    else -> 0L
                },
            )
            }
            val target = client
            if (target != null) {
                publishExecutor.execute {
                    runCatching { target.publish(stamped) }
                }
            }
        }
    }

    /**
     * Host sets/cancels the scheduled room pause (0 = cancel).
     * The player broadcasts it on the next host state (and
     * immediately via its scheduled-pause effect), guests
     * convert it to their clock and pause at the same moment.
     * Guest calls are ignored: the host owns the schedule.
     */
    fun setScheduledPause(atLocalMs: Long) {
        synchronized(lock) {
            if (client == null || !ownIsHost) return
            val now = System.currentTimeMillis()
            val bounded = if (atLocalMs > now) {
                minOf(
                    atLocalMs,
                    now + WatchTogether.MAX_SCHEDULED_PAUSE_MS,
                )
            } else {
                0L
            }
            _state.value = _state.value.copy(
                scheduledPauseAtLocalMs = bounded,
            )
        }
    }

    fun noteLocalChat(text: String) {
        val clean = WatchTogether.cleanText(
            text, WatchTogether.MAX_CHAT_CHARS,
        )
        if (clean.isBlank()) return
        synchronized(lock) {
            _state.value = _state.value.copy(
                chat = (_state.value.chat + "You: $clean").takeLast(50),
            )
        }
    }

    /**
     * Persistable snapshot of the live room (audit C), or
     * null when no room is active. The caller owns storage
     * (preferences/file); restore with [restoreSession].
     */
    fun snapshot(): WatchTogether.PersistedSession? =
        synchronized(lock) {
            val current = _state.value
            if (client == null ||
                !WatchTogether.isJoinableRoomCode(current.code)
            ) {
                null
            } else {
                WatchTogether.PersistedSession(
                    code = WatchTogether.formatCode(current.code),
                    isHost = ownIsHost,
                    memberName = ownMemberName,
                    savedAtMs = System.currentTimeMillis(),
                )
            }
        }

    /**
     * Rejoin a persisted room after process death. Guests
     * rejoin cleanly; a restored host is a new member
     * identity to guests who pinned the old one (see
     * [WatchTogether.PersistedSession]).
     */
    fun restoreSession(
        persisted: WatchTogether.PersistedSession,
    ): Boolean {
        if (!WatchTogether.isJoinableRoomCode(persisted.code)) {
            return false
        }
        start(persisted.code, persisted.isHost, persisted.memberName)
        return active
    }

    fun stop() {
        synchronized(lock) { stopLocked() }
    }

    private fun stopLocked() {
        if (client != null) {
            runCatching {
                if (ownIsHost) {
                    val successor = guard
                        ?.electSuccessorAmongKnown(
                            _state.value.members.keys - memberId,
                        )
                    if (successor != null) {
                        send(
                            WatchTogether.Message(
                                kind = "handover",
                                memberId = memberId,
                                memberName = ownMemberName,
                                isHost = true,
                                successorMemberId = successor,
                            )
                        )
                    }
                }
                send(
                    WatchTogether.Message(
                        kind = "leave", memberId = memberId,
                        isHost = ownIsHost,
                    )
                )
            }
        }
        // Audit2 #32: let queued handover/leave flush before
        // disconnect clears queues; state clears immediately.
        val oldClient = client
        client = null
        if (oldClient != null) {
            sessionScope.launch {
                delay(400L)
                runCatching { oldClient.disconnect() }
            }
        }
        guard = null
        electionJob?.cancel()
        electionJob = null
        expectedHostFingerprint = ""
        ownIsHost = false
        ownMemberName = ""
        clockPingJob?.cancel()
        clockPingJob = null
        clockEstimator.clear()
        outstandingPings.clear()
        lastPongAtByMember.clear()
        localBuffering = false
        bufferingTimeoutJob?.cancel()
        memberExpiryJob?.cancel()
        memberExpiryJob = null
        bufferingSinceByMember.clear()
        lastSeenByMember.clear()
        hostMemberId = null
        _state.value = State()
    }

    val active: Boolean get() = client != null && _state.value.code.isNotBlank()

    /** Handover grace before a host-leave election. */
    const val ELECTION_GRACE_MS = 3_000L
}

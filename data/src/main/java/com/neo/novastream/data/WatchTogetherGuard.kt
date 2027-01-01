package com.neo.novastream.data

// Rate limiter + room guard, extracted verbatim from
// WatchTogether.kt (audit J). Same package.
/**
 * Token-bucket rate limiter (pure + unit-tested). Used globally on
 * inbound MQTT publishes (before decrypt/verify, bounding CPU), per
 * member in the room guard, and on outbound chat/reactions. Legit
 * traffic — host state every 2s, human chat/reactions, buffering
 * transitions — sits far below these rates.
 */
class WatchTogetherRateLimiter(
    private val burst: Int,
    private val refillPerSecond: Double,
) {
    private var tokens = burst.toDouble()
    private var lastMs: Long? = null

    @Synchronized
    fun tryAcquire(nowMs: Long): Boolean {
        val last = lastMs
        if (last == null) {
            lastMs = nowMs
        } else if (nowMs > last) {
            tokens = minOf(
                burst.toDouble(),
                tokens + (nowMs - last) / 1000.0 * refillPerSecond,
            )
            lastMs = nowMs
        }
        if (tokens < 1.0) return false
        tokens -= 1.0
        return true
    }
}

/**
 * Room authority guard: decides which remote messages a session may
 * act on. This is where host pinning lives.
 *
 * Guest side: the first host claim (hello/state with isHost) pins
 * that memberId and its EC key. Afterwards host-authoritative
 * messages (state, host hello, host chat, pong) are accepted only
 * from the pinned member with a valid signature; another member
 * claiming host, the pinned ID with a different key, and any
 * unsigned message (legacy drop) are all dropped. A member who
 * joined as a guest can never upgrade themselves to host.
 *
 * Host side: remote state / host claims are always dropped — the
 * local host is the only authority in its own room.
 *
 * Every memberId is also pinned to its first-seen key, so
 * buffering/ready/chat/leave cannot be spoofed for a member who has
 * already been seen signed. Per-member sequence numbers reject
 * replays of captured signed messages, a per-member token bucket
 * caps message rate, and the member table is capped. Accepted
 * messages are normalized (isHost/identity/text/position only where
 * they are authoritative, display name pinned to first sight) so
 * downstream UI cannot be fooled by fields on the wrong kind.
 */
class WatchTogetherRoomGuard(
    selfIsHost: Boolean,
    private val selfMemberId: String,
    private val roomCode: String,
    private val maxMembers: Int = WatchTogether.MAX_MEMBERS,
    // Host key fingerprint from the invite link (v1.2.399).
    // When present, only that key may establish as host —
    // first-claim by anyone else in the room is dropped.
    // Empty (bare code typed in) keeps legacy first-claim
    // pinning, reported unverified via [hostChainVerified].
    private val expectedHostFingerprint: String = "",
) {
    data class Accepted(
        val message: WatchTogether.Message,
        val isNewMember: Boolean,
        val establishedHost: Boolean,
        // A post-election host claim converged this room on
        // a (possibly different) host; session must resync
        // role/clock. [steppedDown] = we were host and lost.
        val hostChanged: Boolean = false,
        val steppedDown: Boolean = false,
    )

    private enum class Role { UNKNOWN, GUEST, HOST }

    // memberId -> pinned senderKey (signed clients only).
    private val pins = HashMap<String, String>()
    private val roles = HashMap<String, Role>()
    private val names = HashMap<String, String>()
    private val lastSeq = HashMap<String, Long>()
    private val limiters = HashMap<String, WatchTogetherRateLimiter>()

    var pinnedHostMemberId: String? = null
        private set

    var selfIsHost: Boolean = selfIsHost
        private set

    // Election term: 1 = original host. Every handover /
    // election bumps it, so two guests who elected
    // different successors (split) converge: the higher
    // term wins, same term breaks by election hash.
    var currentHostTerm: Long = 1L
        private set
    private var lastHostMessageAtMs: Long = 0L
    private var hostDeparted: Boolean = false

    /** True when the pinned host chain started from the
     *  invite fingerprint (or we are the host). Bare-code
     *  first-claim rooms stay unverified. */
    var hostChainVerified: Boolean = selfIsHost
        private set

    /** Promote self after a signed handover / host-leave election. */
    @Synchronized
    fun becomeHost(term: Long = currentHostTerm + 1L) {
        selfIsHost = true
        pinnedHostMemberId = selfMemberId
        roles[selfMemberId] = Role.HOST
        currentHostTerm = maxOf(currentHostTerm, term)
        hostDeparted = false
    }

    private fun electionHash(id: String): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest("$roomCode|$id".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /** Members this device has actually pinned (signed) —
     *  the only safe election pool. Electing from the UI
     *  member map could name someone another guest never
     *  pinned, splitting the room (v1.2.399). */
    @Synchronized
    fun knownMemberIds(): Set<String> = pins.keys + selfMemberId

    @Synchronized
    fun electSuccessorAmongKnown(
        candidates: Collection<String>,
    ): String? = electSuccessor(
        candidates.filter { it == selfMemberId || it in pins },
    )

    /** Deterministic successor (audit1 #25 mitigation):
     *  smallest SHA-256(roomCode|candidate) — a self-chosen
     *  memberId can no longer simply be "aaaa" to win every
     *  election; winning requires grinding against the room
     *  code. Full host-claim redesign is a protocol decision. */
    fun electSuccessor(candidates: Collection<String>): String? =
        candidates.filter { it.isNotBlank() }
            .minByOrNull { electionHash(it) }

    /** Re-pin host after handover/election (known signed guest). */
    @Synchronized
    fun repinHost(memberId: String): Boolean {
        if (memberId == selfMemberId) { becomeHost(); return true }
        if (pins[memberId].isNullOrEmpty()) return false
        pinnedHostMemberId = memberId
        roles[memberId] = Role.HOST
        currentHostTerm += 1L
        hostDeparted = false
        return true
    }

    /** Known members including self (host establishment may exceed
     * the cap by one so a Sybil-filled room cannot lock the host out). */
    val memberCount: Int
        @Synchronized get() = pins.size + 1

    /** Free a departed guest's slot; pinned host pin is retained
     *  so nobody can re-claim host after the host leaves. */
    @Synchronized
    fun forget(memberId: String) {
        if (memberId == pinnedHostMemberId) {
            // Pin retained (nobody re-claims as the old host)
            // but the room may now accept an elected
            // successor's higher-term claim.
            hostDeparted = true
            limiters.remove(memberId)
            return
        }
        pins.remove(memberId)
        roles.remove(memberId)
        names.remove(memberId)
        lastSeq.remove(memberId)
        limiters.remove(memberId)
    }

    @Synchronized
    fun accept(
        raw: WatchTogether.Message,
        nowMs: Long = System.currentTimeMillis(),
    ): Accepted? {
        if (!WatchTogether.validateMessage(raw)) return null
        if (raw.memberId == selfMemberId) return null

        val signed = raw.senderKey.isNotEmpty()
        val existingPin = pins[raw.memberId]
        val isNewMember = existingPin == null
        if (existingPin != null && existingPin.isNotEmpty()) {
            // Signed pin: only that key, only signed. Checked before
            // signature verification so spoofs cost no crypto.
            if (!signed || raw.senderKey != existingPin) return null
        }
        if (signed && !WatchTogether.verifyMessage(roomCode, raw)) {
            return null
        }

        // Legacy drop (audit C): every message must be
        // signed. Unsigned pre-signing clients are rejected
        // for all kinds, so no memberId can be spoofed
        // through an empty legacy pin.
        if (!signed) return null
        // Clock sync authority: pings go to the host only, and
        // a pong is only ever the pinned host answering.
        if (raw.kind == "ping" &&
            (!selfIsHost || raw.memberId == pinnedHostMemberId)
        ) {
            return null
        }
        if (raw.kind == "pong" &&
            (selfIsHost || raw.memberId != pinnedHostMemberId)
        ) {
            return null
        }
        if (raw.kind == "handover") {
            if (selfIsHost || raw.memberId != pinnedHostMemberId) {
                return null
            }
            val successor = raw.successorMemberId
            if (successor == raw.memberId) return null
            if (successor != selfMemberId &&
                pins[successor].isNullOrEmpty()
            ) {
                return null
            }
        }
        val hostClaim = raw.isHost &&
            (raw.kind == "hello" || raw.kind == "state")
        var establishingHost = false
        var hostChanged = false
        var steppedDown = false
        // Post-election host claim (v1.2.399 split fix): a
        // known pinned guest elected elsewhere announces
        // itself with a higher term (old host departed or
        // silent >=15s — a live host cannot be deposed), or
        // the same post-election term with a winning
        // election hash (two successors elected in a split;
        // the loser steps down). Without this, guests who
        // elected differently dropped each other's host
        // forever and the room stayed split.
        val effectiveTerm = if (raw.hostTerm > 0L) {
            raw.hostTerm
        } else {
            1L
        }
        val currentHostId = if (selfIsHost) {
            selfMemberId
        } else {
            pinnedHostMemberId
        }
        val claimConverges = hostClaim &&
            raw.kind == "hello" &&
            currentHostId != null &&
            raw.memberId != currentHostId &&
            pins[raw.memberId] == raw.senderKey &&
            roles[raw.memberId] == Role.GUEST &&
            (
                (effectiveTerm > currentHostTerm && !selfIsHost &&
                    (hostDeparted ||
                        nowMs - lastHostMessageAtMs >=
                        HOST_CLAIM_SILENCE_MS)) ||
                    (effectiveTerm == currentHostTerm &&
                        currentHostTerm > 1L &&
                        electionHash(raw.memberId) <
                        electionHash(currentHostId))
                )
        if (claimConverges) {
            hostChanged = true
            steppedDown = selfIsHost
        } else if (selfIsHost) {
            // Nobody else is host in our room; state is ours alone.
            if (raw.kind == "state" || hostClaim) return null
        } else if (raw.kind == "state" || hostClaim) {
            // State is host-authoritative and must claim host.
            if (!raw.isHost) return null
            val pinned = pinnedHostMemberId
            if (pinned == null) {
                // A member already seen as a guest cannot promote
                // themselves; the host's first message claims host.
                if (roles[raw.memberId] == Role.GUEST) return null
                // Invite fingerprint: only the real host's key
                // may establish; a faster first-claim by any
                // other room member is dropped, not pinned.
                if (expectedHostFingerprint.isNotEmpty() &&
                    WatchTogether.hostFingerprint(raw.senderKey) !=
                    expectedHostFingerprint
                ) {
                    return null
                }
                establishingHost = true
            } else if (raw.memberId != pinned) {
                return null
            }
        } else if (raw.isHost && raw.memberId != pinnedHostMemberId) {
            // Host-flagged chat/reaction/etc. only from the pinned
            // host (before pinning, host chat is dropped rather
            // than letting a guest chat as "Host"; the next host
            // state/hello establishes the pin).
            return null
        }
        if (!selfIsHost && raw.kind == "hello" && !raw.isHost &&
            raw.memberId == pinnedHostMemberId
        ) {
            return null // pinned host re-joining as guest: downgrade
        }

        if (isNewMember && !establishingHost &&
            pins.size + 1 >= maxMembers
        ) {
            return null
        }

        // Replay: signed messages must carry a positive
        // monotonic seq.
        if (signed && raw.seq <= 0L) return null
        if (raw.seq > 0 && raw.seq <= (lastSeq[raw.memberId] ?: 0L)) {
            return null
        }

        val limiter = limiters.getOrPut(raw.memberId) {
            WatchTogetherRateLimiter(burst = 24, refillPerSecond = 8.0)
        }
        if (!limiter.tryAcquire(nowMs)) return null

        // All checks passed: mutate pins/role/name/seq.
        if (isNewMember) {
            pins[raw.memberId] = raw.senderKey
        } else if (existingPin.isNullOrEmpty() && signed) {
            pins[raw.memberId] = raw.senderKey
        }
        if (establishingHost) {
            pinnedHostMemberId = raw.memberId
            roles[raw.memberId] = Role.HOST
            currentHostTerm = maxOf(currentHostTerm, effectiveTerm)
            hostChainVerified =
                expectedHostFingerprint.isNotEmpty()
            lastHostMessageAtMs = nowMs
            hostDeparted = false
        } else if (hostChanged) {
            val oldHost = currentHostId
            if (oldHost != null && oldHost != selfMemberId) {
                roles[oldHost] = Role.GUEST
            }
            selfIsHost = false
            pinnedHostMemberId = raw.memberId
            roles[raw.memberId] = Role.HOST
            currentHostTerm = effectiveTerm
            lastHostMessageAtMs = nowMs
            hostDeparted = false
        } else if (!raw.isHost && roles[raw.memberId] != Role.HOST) {
            // Any accepted non-host message marks a guest, so a
            // chat-first member cannot later claim host.
            roles[raw.memberId] = Role.GUEST
        }
        if (raw.kind == "handover") {
            // Old host steps down; successor (maybe self) is host.
            roles[raw.memberId] = Role.GUEST
            val newTerm = maxOf(
                currentHostTerm + 1L, effectiveTerm,
            )
            if (raw.successorMemberId == selfMemberId) {
                becomeHost(newTerm)
            } else {
                pinnedHostMemberId = raw.successorMemberId
                roles[raw.successorMemberId] = Role.HOST
                currentHostTerm = newTerm
            }
            hostDeparted = false
            lastHostMessageAtMs = nowMs
        }
        if (!selfIsHost && raw.memberId == pinnedHostMemberId) {
            lastHostMessageAtMs = nowMs
            if (raw.kind != "leave") hostDeparted = false
        }
        if (raw.seq > 0) lastSeq[raw.memberId] = raw.seq
        val cleanName = WatchTogether.cleanText(
            raw.memberName, WatchTogether.MAX_MEMBER_NAME_CHARS,
        )
        if (cleanName.isNotBlank() && raw.memberId !in names) {
            names[raw.memberId] = cleanName
        }
        val hostSender = raw.kind == "handover" ||
            (!selfIsHost && pinnedHostMemberId == raw.memberId)
        val displayName = names[raw.memberId]
            ?: if (hostSender) "Host" else "Guest"
        val normalized = raw.copy(
            memberName = displayName,
            isHost = hostSender,
            identity = if (hostSender &&
                (raw.kind == "hello" || raw.kind == "state")
            ) {
                raw.identity?.let { identity ->
                    identity.copy(
                        title = WatchTogether.cleanText(
                            identity.title,
                            WatchTogether.MAX_TITLE_CHARS,
                        ),
                        canonicalTitle = WatchTogether.cleanText(
                            identity.canonicalTitle,
                            WatchTogether.MAX_TITLE_CHARS,
                        ),
                        aliases = identity.aliases.map {
                            WatchTogether.cleanText(
                                it, WatchTogether.MAX_TITLE_CHARS,
                            )
                        },
                    )
                }
            } else {
                null
            },
            positionMs = if (raw.kind == "state") raw.positionMs else 0L,
            playing = raw.kind == "state" && raw.playing,
            executeAtHostMs = if (raw.kind == "state") {
                raw.executeAtHostMs
            } else {
                0L
            },
            // Scheduled pause is host-authoritative state only;
            // a guest (or chat/hello) carrying one is zeroed.
            scheduledPauseAtHostMs = if (
                hostSender && raw.kind == "state"
            ) {
                raw.scheduledPauseAtHostMs
            } else {
                0L
            },
            successorMemberId = if (raw.kind == "handover") {
                raw.successorMemberId
            } else {
                ""
            },
            // Buffering authority: host state, or the member's
            // own buffering signal. A guest state/hello cannot
            // claim the host is buffering.
            buffering = raw.buffering &&
                (raw.kind == "buffering" ||
                    (hostSender && raw.kind == "state")),
            pingId = if (raw.kind == "ping" ||
                raw.kind == "pong"
            ) {
                raw.pingId
            } else {
                0L
            },
            clientSentAtMs = if (raw.kind == "ping" ||
                raw.kind == "pong"
            ) {
                raw.clientSentAtMs
            } else {
                0L
            },
            hostReceivedAtMs = if (raw.kind == "pong") {
                raw.hostReceivedAtMs
            } else {
                0L
            },
            text = if (raw.kind == "chat" || raw.kind == "reaction") {
                WatchTogether.cleanText(
                    raw.text,
                    if (raw.kind == "reaction") {
                        WatchTogether.MAX_REACTION_CHARS
                    } else {
                        WatchTogether.MAX_CHAT_CHARS
                    },
                )
            } else {
                ""
            },
        )
        return Accepted(
            normalized, isNewMember, establishingHost,
            hostChanged = hostChanged, steppedDown = steppedDown,
        )
    }

    companion object {
        /** Host state arrives every 2s; 15s of silence plus
         *  a higher term is an election, not a coup. */
        const val HOST_CLAIM_SILENCE_MS = 15_000L
    }
}

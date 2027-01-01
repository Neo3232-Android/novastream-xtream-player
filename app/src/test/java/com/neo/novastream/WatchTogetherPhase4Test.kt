package com.neo.novastream

import com.neo.novastream.data.WatchTogether
import com.neo.novastream.data.WatchTogetherRoomGuard
import java.security.KeyPair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 4 Watch Together (v1.2.399): host authority
 * first-claim, election split, buffering resume ~1.5s
 * ahead, buffering pause/seek loop, failed title-switch
 * retry. ~0.5s drift, no micro speed correction anywhere.
 */
class WatchTogetherPhase4Test {

    private val code = "ABCD-EFGH-JKMN"

    private fun signed(
        keys: KeyPair,
        message: WatchTogether.Message,
    ) = WatchTogether.signMessage(code, message, keys)

    private fun hello(
        memberId: String,
        isHost: Boolean,
        seq: Long,
        hostTerm: Long = 0L,
    ) = WatchTogether.Message(
        kind = "hello", memberId = memberId,
        memberName = if (isHost) "Host" else "Guest",
        isHost = isHost, seq = seq, hostTerm = hostTerm,
    )

    @Test
    fun inviteFingerprintPinsRealHostNotFirstClaim() {
        val hostKeys = WatchTogether.newSigningKeyPair()
        val attackerKeys = WatchTogether.newSigningKeyPair()
        val fingerprint = WatchTogether.hostFingerprint(
            WatchTogether.senderKeyOf(hostKeys),
        )
        // Invite round-trips code + fingerprint; bare code
        // carries none.
        val invite = WatchTogether.parseInviteDetails(
            WatchTogether.inviteText(code, "Film", fingerprint),
        )
        assertEquals(code, invite?.code)
        assertEquals(fingerprint, invite?.hostFingerprint)
        assertEquals(
            "", WatchTogether.parseInviteDetails(code)
                ?.hostFingerprint,
        )

        val guard = WatchTogetherRoomGuard(
            selfIsHost = false, selfMemberId = "selfGuest",
            roomCode = code,
            expectedHostFingerprint = fingerprint,
        )
        // Attacker claims host first: dropped, not pinned.
        assertNull(
            guard.accept(
                signed(attackerKeys, hello("attacker", true, 1)),
                nowMs = 1_000L,
            ),
        )
        assertNull(guard.pinnedHostMemberId)
        // Real host establishes and the chain is verified.
        val accepted = guard.accept(
            signed(hostKeys, hello("realHost", true, 1)),
            nowMs = 2_000L,
        )
        assertNotNull(accepted)
        assertTrue(accepted!!.establishedHost)
        assertEquals("realHost", guard.pinnedHostMemberId)
        assertTrue(guard.hostChainVerified)

        // Bare-code room: first-claim still works (compat)
        // but is reported unverified.
        val bare = WatchTogetherRoomGuard(
            selfIsHost = false, selfMemberId = "selfGuest",
            roomCode = code,
        )
        assertNotNull(
            bare.accept(
                signed(hostKeys, hello("realHost", true, 1)),
                nowMs = 1_000L,
            ),
        )
        assertFalse(bare.hostChainVerified)
    }

    @Test
    fun electionSplitConvergesOnOneHost() {
        val hostKeys = WatchTogether.newSigningKeyPair()
        val aKeys = WatchTogether.newSigningKeyPair()
        val bKeys = WatchTogether.newSigningKeyPair()

        // Guest guard: host established, A and B known
        // guests. A live host cannot be deposed by a
        // higher-term claim; once the host departs, the
        // elected successor's claim converges the room.
        val guard = WatchTogetherRoomGuard(
            selfIsHost = false, selfMemberId = "selfGuest",
            roomCode = code,
        )
        guard.accept(
            signed(hostKeys, hello("host1", true, 1)),
            nowMs = 10_000L,
        )
        guard.accept(
            signed(aKeys, hello("guestA", false, 1)),
            nowMs = 10_100L,
        )
        guard.accept(
            signed(bKeys, hello("guestB", false, 1)),
            nowMs = 10_200L,
        )
        assertNull(
            guard.accept(
                signed(aKeys, hello("guestA", true, 2, 2L)),
                nowMs = 11_000L,
            ),
        )
        assertEquals("host1", guard.pinnedHostMemberId)
        // Election pool is pinned members only.
        assertEquals(
            setOf("selfGuest", "host1", "guestA", "guestB"),
            guard.knownMemberIds(),
        )
        assertNull(
            guard.electSuccessorAmongKnown(listOf("stranger")),
        )
        guard.forget("host1")
        val converged = guard.accept(
            signed(aKeys, hello("guestA", true, 3, 2L)),
            nowMs = 12_000L,
        )
        assertNotNull(converged)
        assertTrue(converged!!.hostChanged)
        assertEquals("guestA", guard.pinnedHostMemberId)
        assertEquals(2L, guard.currentHostTerm)

        // Losing successor steps down: two hosts elected in
        // a split at the same term, election hash decides.
        val probe = WatchTogetherRoomGuard(
            selfIsHost = false, selfMemberId = "probe",
            roomCode = code,
        )
        val winner = probe.electSuccessor(
            listOf("succA", "succB"),
        )!!
        val loser = if (winner == "succA") "succB" else "succA"
        val winnerKeys = WatchTogether.newSigningKeyPair()
        val loserGuard = WatchTogetherRoomGuard(
            selfIsHost = false, selfMemberId = loser,
            roomCode = code,
        )
        loserGuard.accept(
            signed(hostKeys, hello("host1", true, 1)),
            nowMs = 10_000L,
        )
        loserGuard.accept(
            signed(winnerKeys, hello(winner, false, 1)),
            nowMs = 10_100L,
        )
        loserGuard.becomeHost() // term 2, split election
        assertTrue(loserGuard.selfIsHost)
        val stepped = loserGuard.accept(
            signed(winnerKeys, hello(winner, true, 2, 2L)),
            nowMs = 11_000L,
        )
        assertNotNull(stepped)
        assertTrue(stepped!!.hostChanged)
        assertTrue(stepped.steppedDown)
        assertFalse(loserGuard.selfIsHost)
        assertEquals(winner, loserGuard.pinnedHostMemberId)
    }

    @Test
    fun bufferingResumeGuestNotAheadOfHost() {
        // Host paused for buffering at 60s, scheduled resume
        // executes in 1.5s: broadcast position is the
        // position AT execute (60s, host does not move
        // while paused).
        val broadcast = WatchTogether.scheduledResumePositionMs(
            currentPositionMs = 60_000L,
            hostPlaying = false, delayMs = 1_500L,
        )
        assertEquals(60_000L, broadcast)
        // Guest reads host position now as 58.5s (still
        // behind the execute point) and seeks to exactly
        // 60s to play together — not 61.5s ahead.
        val hostNow = WatchTogether.projectedHostPosition(
            hostPositionMs = broadcast, hostPlaying = true,
            executeAtLocalMs = 11_500L, nowLocalMs = 10_000L,
        )
        assertEquals(58_500L, hostNow)
        assertEquals(
            60_000L,
            WatchTogether.scheduledSeekTarget(hostNow, 1_500L),
        )
        // Playing host pressing play: will be 1.5s further
        // at execute, guest target matches that point.
        assertEquals(
            61_500L,
            WatchTogether.scheduledResumePositionMs(
                60_000L, hostPlaying = true, delayMs = 1_500L,
            ),
        )
    }

    @Test
    fun bufferingNeverSeekLoopsAndResumeStaysArmed() {
        // Guest buffering + stale host-playing state: hold,
        // never scheduled-resume/seek on every 2s state.
        assertEquals(
            WatchTogether.SyncAction.NONE,
            WatchTogether.syncDecision(
                guestPositionMs = 60_000L, guestPlaying = false,
                hostPositionMs = 61_000L, hostPlaying = true,
                guestBuffering = true,
            ),
        )
        assertEquals(
            WatchTogether.SyncAction.PAUSE,
            WatchTogether.syncDecision(
                guestPositionMs = 60_000L, guestPlaying = true,
                hostPositionMs = 61_000L, hostPlaying = true,
                roomPausedForBuffering = true,
            ),
        )
        // Resume grace: 0.6s drift right after resume does
        // not hard-seek (seek -> rebuffer loop); after the
        // grace, >0.5s drift still hard-seeks; a 3s miss
        // seeks even inside grace. No speed correction.
        assertEquals(
            WatchTogether.SyncAction.NONE,
            WatchTogether.syncDecision(
                60_000L, true, 60_600L, true,
                msSinceResume = 1_000L,
            ),
        )
        assertEquals(
            WatchTogether.SyncAction.HARD_SEEK,
            WatchTogether.syncDecision(
                60_000L, true, 60_600L, true,
                msSinceResume = 5_000L,
            ),
        )
        assertEquals(
            WatchTogether.SyncAction.HARD_SEEK,
            WatchTogether.syncDecision(
                60_000L, true, 63_000L, true,
                msSinceResume = 1_000L,
            ),
        )
        // Host armed-resume survives rebuffering inside the
        // 1.5s window instead of parking the room paused.
        assertEquals(
            WatchTogether.HostBufferAction.PAUSE_ROOM,
            WatchTogether.hostBufferAction(
                roomPausedForBuffering = true,
                playWhenReady = true, armed = false,
            ),
        )
        assertEquals(
            WatchTogether.HostBufferAction.STAY_ARMED,
            WatchTogether.hostBufferAction(
                roomPausedForBuffering = true,
                playWhenReady = false, armed = true,
            ),
        )
        assertEquals(
            WatchTogether.HostBufferAction.SCHEDULE_RESUME,
            WatchTogether.hostBufferAction(
                roomPausedForBuffering = false,
                playWhenReady = false, armed = true,
            ),
        )
        assertEquals(
            WatchTogether.HostBufferAction.NONE,
            WatchTogether.hostBufferAction(
                roomPausedForBuffering = false,
                playWhenReady = false, armed = false,
            ),
        )
    }

    @Test
    fun failedSwitchRetriesBoundedAndSpaced() {
        val guest = WatchTogether.Identity(
            title = "Show", canonicalTitle = "Show",
            type = "SERIES", season = 1, episode = 2,
        )
        val host = guest.copy(episode = 3)
        val key = WatchTogether.identityKey(host)
        // One failure: no instant retry storm, but a spaced
        // retry is allowed (catalog may finish loading).
        val oneFailure = mapOf(
            key to WatchTogether.SwitchAttempt(1, 100_000L),
        )
        assertEquals(
            WatchTogether.GuestSwitch.ALREADY_TRIED,
            WatchTogether.guestSwitchDecision(
                guest, host, oneFailure, nowMs = 105_000L,
            ),
        )
        assertEquals(
            WatchTogether.GuestSwitch.SWITCH,
            WatchTogether.guestSwitchDecision(
                guest, host, oneFailure, nowMs = 121_000L,
            ),
        )
        // Bounded: after max failures it stops for good.
        val exhausted = mapOf(
            key to WatchTogether.SwitchAttempt(
                WatchTogether.SWITCH_MAX_FAILURES, 100_000L,
            ),
        )
        assertEquals(
            WatchTogether.GuestSwitch.ALREADY_TRIED,
            WatchTogether.guestSwitchDecision(
                guest, host, exhausted, nowMs = 999_000L,
            ),
        )
        // Same title never switches.
        assertEquals(
            WatchTogether.GuestSwitch.NONE,
            WatchTogether.guestSwitchDecision(
                guest, guest, emptyMap(), nowMs = 0L,
            ),
        )
    }
}

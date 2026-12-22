package com.neo.novastream

import com.neo.novastream.data.MqttPacketFramer
import com.neo.novastream.data.MqttPublishQueue
import com.neo.novastream.data.WatchTogether
import com.neo.novastream.data.WatchTogetherClient
import com.neo.novastream.data.WatchTogetherRateLimiter
import com.neo.novastream.data.WatchTogetherRoomGuard
import java.security.KeyPair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Watch Together hardening: host pinning (signed + legacy), room
 * code strength/compat, and MQTT payload/rate/member/string caps.
 * Sync behavior itself (0.5s hard seek, no speed correction) is
 * covered by the existing tests and unchanged.
 */
class WatchTogetherSecurityTest {

    private val code = "ABCD-EFGH-JKMN"

    private fun identity() = WatchTogether.Identity(
        title = "The Matrix",
        canonicalTitle = "The Matrix",
        year = 1999,
        type = "VOD",
    )

    private fun signed(
        keyPair: KeyPair,
        message: WatchTogether.Message,
        roomCode: String = code,
    ): WatchTogether.Message =
        WatchTogether.signMessage(roomCode, message, keyPair)

    private fun hostState(
        memberId: String,
        seq: Long,
        positionMs: Long = 60_000L,
    ) = WatchTogether.Message(
        kind = "state",
        memberId = memberId,
        memberName = "Host",
        isHost = true,
        identity = identity(),
        positionMs = positionMs,
        playing = true,
        seq = seq,
    )

    private fun guestGuard() = WatchTogetherRoomGuard(
        selfIsHost = false,
        selfMemberId = "selfGuest",
        roomCode = code,
    )

    // ---- Room codes ----

    @Test
    fun roomCodeIsLongerGroupedAndUnambiguous() {
        val alphabet = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
        val codes = (1..200).map { WatchTogether.newRoomCode() }
        for (roomCode in codes) {
            assertEquals(14, roomCode.length) // XXXX-XXXX-XXXX
            assertEquals(12, WatchTogether.normalizeCode(roomCode).length)
            assertTrue(
                WatchTogether.normalizeCode(roomCode)
                    .all { it in alphabet },
            )
            assertTrue(WatchTogether.isJoinableRoomCode(roomCode))
        }
        // SecureRandom output: collisions in 200 draws would be a bug.
        assertTrue(codes.toSet().size > 190)
    }

    @Test
    fun legacyCodesDroppedNewCodesJoinableOthersRejected() {
        // Legacy drop (audit C): pre-hardening 8-char codes no
        // longer join; they are only recognized so the UI can
        // say the room is from an old version.
        assertFalse(WatchTogether.isJoinableRoomCode("ABCD-2345"))
        assertFalse(WatchTogether.isJoinableRoomCode("abcd2345"))
        assertTrue(WatchTogether.isLegacyRoomCode("ABCD-2345"))
        assertTrue(WatchTogether.isLegacyRoomCode("abcd2345"))
        assertFalse(WatchTogether.isLegacyRoomCode(code))
        // New 12-char codes, with or without grouping/lowercase.
        assertTrue(WatchTogether.isJoinableRoomCode(code))
        assertTrue(WatchTogether.isJoinableRoomCode("abcdefghjkmn"))
        // Truncated, overlong, and never-minted characters rejected.
        assertFalse(WatchTogether.isJoinableRoomCode("ABCD-23"))
        assertFalse(WatchTogether.isJoinableRoomCode("ABCD-EFGH-J"))
        assertFalse(WatchTogether.isJoinableRoomCode("ABCD-EFGH-JKMN-P"))
        assertFalse(WatchTogether.isJoinableRoomCode("ABCO-2345"))
        assertFalse(WatchTogether.isJoinableRoomCode(""))
    }

    @Test
    fun codeDerivationUnchangedForCrossVersionRooms() {
        // Same normalized code -> same topic/key regardless of
        // grouping or case (derivation is unchanged; legacy
        // 8-char codes are rejected at join, not here).
        assertEquals(
            WatchTogether.topicFor("ABCD-2345"),
            WatchTogether.topicFor("abcd2345"),
        )
        val encrypted = WatchTogether.encrypt(code, "hello room")
        assertEquals(
            "hello room",
            WatchTogether.decrypt("abcdefghjkmn", encrypted),
        )
        assertNull(WatchTogether.decrypt("ABCD-2345", encrypted))
    }

    @Test
    fun cloudflareRelayUrlCarriesOnlyRoomHash() {
        val url = WatchTogether.cloudflareRoomUrl(code)
        assertEquals(
            "wss://streamora-watch.dealhunt-gdh.workers.dev" +
                "/v1/room/" + WatchTogether.roomHash(code),
            url,
        )
        assertTrue(WatchTogether.roomHash(code).matches(Regex("[0-9a-f]{64}")))
        assertFalse(url.contains("ABCD"))
        assertEquals(
            WatchTogether.topicFor(code),
            "streamora/wt/" + WatchTogether.roomHash(code),
        )
    }

    // ---- Signing ----

    @Test
    fun signVerifyRoundTripTamperAndRoomBinding() {
        val keys = WatchTogether.newSigningKeyPair()
        val message = signed(keys, hostState("host1", seq = 10))
        assertTrue(WatchTogether.verifyMessage(code, message))
        // Tampered position breaks the signature.
        assertFalse(
            WatchTogether.verifyMessage(
                code, message.copy(positionMs = 0L),
            ),
        )
        // Captured message cannot replay into another room.
        assertFalse(
            WatchTogether.verifyMessage("WXYZ-2345-6789", message),
        )
        // Unsigned / half-signed never verify.
        assertFalse(
            WatchTogether.verifyMessage(code, hostState("host1", 10)),
        )
        assertFalse(
            WatchTogether.verifyMessage(
                code, message.copy(signature = ""),
            ),
        )
    }

    // ---- Host pinning ----

    @Test
    fun guestPinsSignedHostAndRejectsImpostors() {
        val guard = guestGuard()
        val hostKeys = WatchTogether.newSigningKeyPair()
        val attackerKeys = WatchTogether.newSigningKeyPair()

        val established = guard.accept(
            signed(hostKeys, hostState("host1", seq = 100)),
        )
        assertNotNull(established)
        assertTrue(established!!.establishedHost)
        assertEquals("host1", guard.pinnedHostMemberId)
        assertTrue(established.message.isHost)

        // Another member claiming host with their own valid key.
        assertNull(
            guard.accept(
                signed(attackerKeys, hostState("guest9", seq = 101)),
            ),
        )
        // Copying the pinned host memberId with a different key.
        assertNull(
            guard.accept(
                signed(attackerKeys, hostState("host1", seq = 102)),
            ),
        )
        // Unsigned downgrade using the pinned host memberId.
        assertNull(guard.accept(hostState("host1", seq = 103)))
        // Host-flagged chat from a non-host member.
        assertNull(
            guard.accept(
                signed(
                    attackerKeys,
                    WatchTogether.Message(
                        kind = "chat", memberId = "guest9",
                        memberName = "Host", isHost = true,
                        text = "seek to the end", seq = 104,
                    ),
                ),
            ),
        )
        // The real host still works, including host chat.
        assertNotNull(
            guard.accept(
                signed(hostKeys, hostState("host1", seq = 105)),
            ),
        )
        val hostChat = guard.accept(
            signed(
                hostKeys,
                WatchTogether.Message(
                    kind = "chat", memberId = "host1",
                    memberName = "Host", isHost = true,
                    text = "ready?", seq = 106,
                ),
            ),
        )
        assertNotNull(hostChat)
        assertTrue(hostChat!!.message.isHost)
    }

    @Test
    fun guestWhoJoinedAsGuestCannotPromoteToHost() {
        val guard = guestGuard()
        val guestKeys = WatchTogether.newSigningKeyPair()
        assertNotNull(
            guard.accept(
                signed(
                    guestKeys,
                    WatchTogether.Message(
                        kind = "hello", memberId = "guest1",
                        memberName = "Guest", isHost = false, seq = 1,
                    ),
                ),
            ),
        )
        assertNull(
            guard.accept(signed(guestKeys, hostState("guest1", seq = 2))),
        )
        assertNull(guard.pinnedHostMemberId)
    }

    @Test
    fun hostSideRejectsRemoteStateAndHostClaims() {
        val guard = WatchTogetherRoomGuard(
            selfIsHost = true,
            selfMemberId = "selfHost",
            roomCode = code,
        )
        val guestKeys = WatchTogether.newSigningKeyPair()
        assertNull(
            guard.accept(signed(guestKeys, hostState("guest1", seq = 1))),
        )
        assertNull(
            guard.accept(
                signed(
                    guestKeys,
                    WatchTogether.Message(
                        kind = "hello", memberId = "guest1",
                        memberName = "Guest", isHost = true, seq = 2,
                    ),
                ),
            ),
        )
        // Ordinary guest traffic still flows, normalized non-host.
        val chat = guard.accept(
            signed(
                guestKeys,
                WatchTogether.Message(
                    kind = "chat", memberId = "guest1",
                    memberName = "Guest", isHost = true,
                    text = "hi", seq = 3,
                ),
            ),
        )
        assertNotNull(chat)
        assertFalse(chat!!.message.isHost)
        assertNull(chat.message.identity)
    }

    @Test
    fun legacyUnsignedHostRejectedAfterSunset() {
        val guard = guestGuard()
        // Legacy sunset: unsigned host authority is rejected.
        assertNull(guard.accept(hostState("oldHost", seq = 100)))
        val hostKeys = WatchTogether.newSigningKeyPair()
        val established = guard.accept(
            signed(hostKeys, hostState("oldHost", seq = 101)),
        )
        assertNotNull(established)
        assertTrue(established!!.establishedHost)
        assertNull(guard.accept(hostState("oldHost", seq = 102)))
    }

    @Test
    fun signedHandoverPromotesKnownGuest() {
        val guard = guestGuard()
        val hostKeys = WatchTogether.newSigningKeyPair()
        val guestKeys = WatchTogether.newSigningKeyPair()
        assertNotNull(
            guard.accept(signed(hostKeys, hostState("host1", seq = 1))),
        )
        assertNotNull(
            guard.accept(
                signed(
                    guestKeys,
                    WatchTogether.Message(
                        kind = "hello", memberId = "guest1",
                        memberName = "Guest", seq = 1,
                    ),
                ),
            ),
        )
        // Unsigned / guest-sent handover is rejected.
        assertNull(
            guard.accept(
                WatchTogether.Message(
                    kind = "handover", memberId = "host1", isHost = true,
                    successorMemberId = "guest1", seq = 2,
                ),
            ),
        )
        val handed = guard.accept(
            signed(
                hostKeys,
                WatchTogether.Message(
                    kind = "handover", memberId = "host1", isHost = true,
                    successorMemberId = "guest1", seq = 3,
                ),
            ),
        )
        assertNotNull(handed)
        assertEquals("guest1", guard.pinnedHostMemberId)
        // New host state is accepted; old host state is not.
        assertNotNull(
            guard.accept(signed(guestKeys, hostState("guest1", seq = 2))),
        )
        assertNull(
            guard.accept(signed(hostKeys, hostState("host1", seq = 4))),
        )
    }

    @Test
    fun memberPinningBlocksBufferingChatAndLeaveSpoofing() {
        val guard = WatchTogetherRoomGuard(
            selfIsHost = true,
            selfMemberId = "selfHost",
            roomCode = code,
        )
        val guestKeys = WatchTogether.newSigningKeyPair()
        val attackerKeys = WatchTogether.newSigningKeyPair()
        assertNotNull(
            guard.accept(
                signed(
                    guestKeys,
                    WatchTogether.Message(
                        kind = "hello", memberId = "guest1",
                        memberName = "Real Guest", seq = 1,
                    ),
                ),
            ),
        )
        // Spoofed buffering (would pause the room) with another key,
        // unsigned, and a spoofed leave are all dropped.
        assertNull(
            guard.accept(
                signed(
                    attackerKeys,
                    WatchTogether.Message(
                        kind = "buffering", memberId = "guest1", seq = 2,
                    ),
                ),
            ),
        )
        assertNull(
            guard.accept(
                WatchTogether.Message(
                    kind = "buffering", memberId = "guest1", seq = 2,
                ),
            ),
        )
        assertNull(
            guard.accept(
                signed(
                    attackerKeys,
                    WatchTogether.Message(
                        kind = "leave", memberId = "guest1", seq = 3,
                    ),
                ),
            ),
        )
        // The real guest can still buffer and chat; the display name
        // stays the pinned hello name, not a per-message rename.
        assertNotNull(
            guard.accept(
                signed(
                    guestKeys,
                    WatchTogether.Message(
                        kind = "buffering", memberId = "guest1", seq = 2,
                    ),
                ),
            ),
        )
        val chat = guard.accept(
            signed(
                guestKeys,
                WatchTogether.Message(
                    kind = "chat", memberId = "guest1",
                    memberName = "Host", text = "hello", seq = 3,
                ),
            ),
        )
        assertEquals("Real Guest", chat!!.message.memberName)
    }

    @Test
    fun replayedSignedMessagesRejected() {
        val guard = guestGuard()
        val hostKeys = WatchTogether.newSigningKeyPair()
        val state = signed(hostKeys, hostState("host1", seq = 500))
        assertNotNull(guard.accept(state))
        assertNull(guard.accept(state)) // exact replay
        assertNull(
            guard.accept(
                signed(hostKeys, hostState("host1", seq = 499)),
            ),
        )
        assertNotNull(
            guard.accept(
                signed(hostKeys, hostState("host1", seq = 501)),
            ),
        )
    }

    @Test
    fun guestStateWithoutHostClaimOrIdentityRejected() {
        val guard = guestGuard()
        val keys = WatchTogether.newSigningKeyPair()
        assertNull(
            guard.accept(
                signed(
                    keys,
                    hostState("host1", seq = 1).copy(isHost = false),
                ),
            ),
        )
        assertNull(
            guard.accept(
                signed(
                    keys,
                    hostState("host1", seq = 2).copy(identity = null),
                ),
            ),
        )
        assertNull(guard.pinnedHostMemberId)
    }

    // ---- Caps: strings, members, rate ----

    @Test
    fun inboundStringAndStructureCaps() {
        val base = WatchTogether.Message(
            kind = "chat", memberId = "guest1",
            memberName = "Guest", text = "hi",
        )
        assertTrue(WatchTogether.validateMessage(base))
        assertFalse(
            WatchTogether.validateMessage(
                base.copy(text = "x".repeat(501)),
            ),
        )
        assertFalse(
            WatchTogether.validateMessage(
                base.copy(memberName = "x".repeat(65)),
            ),
        )
        assertFalse(
            WatchTogether.validateMessage(
                base.copy(memberId = "bad id!"),
            ),
        )
        assertFalse(
            WatchTogether.validateMessage(base.copy(kind = "admin")),
        )
        assertFalse(
            WatchTogether.validateMessage(
                base.copy(kind = "reaction", text = "x".repeat(33)),
            ),
        )
        val state = hostState("host1", seq = 1)
        assertFalse(
            WatchTogether.validateMessage(
                state.copy(positionMs = -1L),
            ),
        )
        assertFalse(
            WatchTogether.validateMessage(
                state.copy(
                    identity = identity().copy(
                        aliases = (1..9).map { "alias$it" },
                    ),
                ),
            ),
        )
        assertFalse(
            WatchTogether.validateMessage(
                state.copy(
                    identity = identity().copy(title = "x".repeat(257)),
                ),
            ),
        )
        assertFalse(
            WatchTogether.validateMessage(
                state.copy(
                    identity = identity().copy(type = "RADIO"),
                ),
            ),
        )
        // Oversized plaintext never reaches the JSON parser.
        assertNull(
            WatchTogether.decodeMessage(
                "x".repeat(WatchTogether.MAX_PLAINTEXT_BYTES + 1),
            ),
        )
        // Half-signed messages are invalid at decode too.
        val halfSigned = WatchTogether.encodeMessage(
            base.copy(senderKey = "AAAA"),
        )
        assertNull(WatchTogether.decodeMessage(halfSigned))
    }

    @Test
    fun outboundSanitizeTruncatesAndStripsControls() {
        val clean = WatchTogether.sanitizeOutbound(
            WatchTogether.Message(
                kind = "chat", memberId = "guest1",
                memberName = "Gu\nest" + "x".repeat(100),
                text = "hi\r\nthere" + "y".repeat(600),
                senderKey = "stale", signature = "stale",
            ),
        )
        assertEquals(
            WatchTogether.MAX_MEMBER_NAME_CHARS,
            clean.memberName.length,
        )
        assertFalse(clean.memberName.contains("\n"))
        assertEquals(WatchTogether.MAX_CHAT_CHARS, clean.text.length)
        assertFalse(clean.text.contains("\n"))
        assertEquals("", clean.senderKey)
        assertEquals("", clean.signature)
        assertTrue(WatchTogether.validateMessage(clean))
    }

    @Test
    fun memberCapBoundsRoomButHostCanStillEstablish() {
        val guard = guestGuard()
        // Fill the room with legacy guests (self + 31 = cap of 32).
        for (i in 1..31) {
            assertNotNull(
                guard.accept(
                    WatchTogether.Message(
                        kind = "hello", memberId = "guest$i",
                        memberName = "Guest", seq = 1,
                    ),
                ),
            )
        }
        assertEquals(WatchTogether.MAX_MEMBERS, guard.memberCount)
        assertNull(
            guard.accept(
                WatchTogether.Message(
                    kind = "hello", memberId = "guest32",
                    memberName = "Guest", seq = 1,
                ),
            ),
        )
        // A Sybil-filled room cannot lock the real host out.
        val hostKeys = WatchTogether.newSigningKeyPair()
        assertNotNull(
            guard.accept(
                signed(hostKeys, hostState("host1", seq = 10)),
            ),
        )
        assertEquals("host1", guard.pinnedHostMemberId)
    }

    @Test
    fun perMemberRateCapAndRefill() {
        val guard = WatchTogetherRoomGuard(
            selfIsHost = true,
            selfMemberId = "selfHost",
            roomCode = code,
        )
        val keys = WatchTogether.newSigningKeyPair()
        var accepted = 0
        for (seq in 1L..40L) {
            val result = guard.accept(
                signed(
                    keys,
                    WatchTogether.Message(
                        kind = "chat", memberId = "guest1",
                        memberName = "Guest", text = "spam", seq = seq,
                    ),
                ),
                nowMs = 1_000L,
            )
            if (result != null) accepted++
        }
        assertEquals(24, accepted) // burst cap, rest dropped
        // After refill time passes, the member can speak again.
        assertNotNull(
            guard.accept(
                signed(
                    keys,
                    WatchTogether.Message(
                        kind = "chat", memberId = "guest1",
                        memberName = "Guest", text = "back", seq = 100,
                    ),
                ),
                nowMs = 3_000L,
            ),
        )
    }

    @Test
    fun rateLimiterBurstRefillAndClockSkew() {
        val limiter = WatchTogetherRateLimiter(
            burst = 3, refillPerSecond = 2.0,
        )
        assertTrue(limiter.tryAcquire(0L))
        assertTrue(limiter.tryAcquire(0L))
        assertTrue(limiter.tryAcquire(0L))
        assertFalse(limiter.tryAcquire(0L))
        assertFalse(limiter.tryAcquire(250L)) // half a token
        assertTrue(limiter.tryAcquire(500L)) // one whole token
        assertFalse(limiter.tryAcquire(100L)) // clock went backwards
        // Long idle refills only up to the burst cap.
        assertTrue(limiter.tryAcquire(60_000L))
        assertTrue(limiter.tryAcquire(60_000L))
        assertTrue(limiter.tryAcquire(60_000L))
        assertFalse(limiter.tryAcquire(60_000L))
    }

    // ---- Caps: MQTT framing / payload / queue ----

    @Test
    fun framerRejectsOversizedDeclaredPacket() {
        val framer = MqttPacketFramer()
        // PUBLISH declaring a 20_000-byte remaining length (> cap):
        // broken immediately, without buffering the body.
        val header = byteArrayOf(0x30, 0xA0.toByte(), 0x9C.toByte(), 0x01)
        assertTrue(framer.feed(header).isEmpty())
        assertTrue(framer.isBroken)
        // Further bytes are ignored until reset (client reconnects).
        assertTrue(
            framer.feed(byteArrayOf(0xD0.toByte(), 0)).isEmpty(),
        )
        framer.reset()
        assertFalse(framer.isBroken)
        val pingresp = byteArrayOf(0xD0.toByte(), 0)
        val packets = framer.feed(pingresp)
        assertEquals(1, packets.size)
        assertTrue(packets[0].contentEquals(pingresp))
    }

    @Test
    fun framerRejectsMalformedRemainingLength() {
        val framer = MqttPacketFramer()
        // Remaining-length continuation beyond the 4-byte maximum.
        val malformed = byteArrayOf(
            0x30, 0x80.toByte(), 0x80.toByte(), 0x80.toByte(),
            0x80.toByte(), 0x01,
        )
        assertTrue(framer.feed(malformed).isEmpty())
        assertTrue(framer.isBroken)
    }

    @Test
    fun framerStillHandlesCoalescedAndFragmented() {
        val publish = WatchTogetherClient.mqttPublish("t/topic", "hello")
        val framer = MqttPacketFramer()
        val packets = framer.feed(publish + publish)
        assertEquals(2, packets.size)
        assertFalse(framer.isBroken)
        val framer2 = MqttPacketFramer()
        var out: List<ByteArray> = emptyList()
        for (byte in publish) {
            out = framer2.feed(byteArrayOf(byte))
        }
        assertEquals(1, out.size)
        assertTrue(out[0].contentEquals(publish))
    }

    @Test
    fun payloadCapsOnEncryptDecryptAndMqttPublish() {
        assertNull(
            WatchTogether.decrypt(
                code,
                "A".repeat(
                    WatchTogether.MAX_ENCRYPTED_PAYLOAD_CHARS + 1,
                ),
            ),
        )
        var encryptThrew = false
        try {
            WatchTogether.encrypt(
                code,
                "x".repeat(WatchTogether.MAX_PLAINTEXT_BYTES + 1),
            )
        } catch (e: IllegalArgumentException) {
            encryptThrew = true
        }
        assertTrue(encryptThrew)
        var publishThrew = false
        try {
            WatchTogetherClient.mqttPublish(
                "t/topic",
                "x".repeat(
                    WatchTogether.MAX_ENCRYPTED_PAYLOAD_CHARS + 1,
                ),
            )
        } catch (e: IllegalArgumentException) {
            publishThrew = true
        }
        assertTrue(publishThrew)
    }

    @Test
    fun publishQueueByteCapAndOversizedPacket() {
        val queue = MqttPublishQueue(maxSize = 64, maxBytes = 100)
        queue.enqueue("chat", ByteArray(60))
        queue.enqueue("chat", ByteArray(60)) // evicts the first
        assertEquals(1, queue.size())
        assertEquals(60, queue.byteSize())
        // A packet over the MQTT cap is never queued.
        queue.enqueue(
            "chat",
            ByteArray(WatchTogether.MAX_MQTT_PACKET_BYTES + 1),
        )
        assertEquals(1, queue.size())
        queue.drain()
        assertEquals(0, queue.byteSize())
    }

    @Test
    fun scheduledPauseValidationBounds() {
        val now = 1_700_000_000_000L
        val base = hostState("host1", 10).copy(sentAtHostMs = now)
        // 10 min out: fine. Beyond the 60 min cap: rejected.
        assertTrue(
            WatchTogether.validateMessage(
                base.copy(scheduledPauseAtHostMs = now + 600_000L),
            ),
        )
        assertFalse(
            WatchTogether.validateMessage(
                base.copy(
                    scheduledPauseAtHostMs = now +
                        WatchTogether.MAX_SCHEDULED_PAUSE_MS + 1,
                ),
            ),
        )
        assertFalse(
            WatchTogether.validateMessage(
                base.copy(scheduledPauseAtHostMs = -1L),
            ),
        )
        // Round-trips through encode/decode (old clients ignore
        // the unknown field; new ones read it).
        val decoded = WatchTogether.decodeMessage(
            WatchTogether.encodeMessage(
                base.copy(scheduledPauseAtHostMs = now + 600_000L),
            ),
        )
        assertEquals(now + 600_000L, decoded?.scheduledPauseAtHostMs)
    }

    @Test
    fun scheduledPauseOnlyFromPinnedHostState() {
        val hostKeys = WatchTogether.newSigningKeyPair()
        val guestKeys = WatchTogether.newSigningKeyPair()
        val guard = guestGuard()
        val now = System.currentTimeMillis()
        // Host state carrying a schedule: accepted as-is.
        val accepted = guard.accept(
            signed(
                hostKeys,
                hostState("host1", now).copy(
                    sentAtHostMs = now,
                    scheduledPauseAtHostMs = now + 600_000L,
                ),
            ),
        )
        assertEquals(
            now + 600_000L,
            accepted?.message?.scheduledPauseAtHostMs,
        )
        // Guest chat carrying one: zeroed by normalization.
        val guestChat = guard.accept(
            signed(
                guestKeys,
                WatchTogether.Message(
                    kind = "chat",
                    memberId = "guest1",
                    memberName = "Guest",
                    text = "hi",
                    sentAtHostMs = now,
                    seq = now + 1,
                    scheduledPauseAtHostMs = now + 600_000L,
                ),
            ),
        )
        assertEquals(0L, guestChat?.message?.scheduledPauseAtHostMs)
        // Outbound sanitize: only host state keeps a schedule,
        // clamped to the cap.
        val clamped = WatchTogether.sanitizeOutbound(
            hostState("host1", now).copy(
                sentAtHostMs = now,
                scheduledPauseAtHostMs = now + 86_400_000L,
            ),
        )
        assertEquals(
            now + WatchTogether.MAX_SCHEDULED_PAUSE_MS,
            clamped.scheduledPauseAtHostMs,
        )
        val guestOut = WatchTogether.sanitizeOutbound(
            WatchTogether.Message(
                kind = "chat",
                memberId = "guest1",
                text = "hi",
                scheduledPauseAtHostMs = now + 600_000L,
            ),
        )
        assertEquals(0L, guestOut.scheduledPauseAtHostMs)
    }
}

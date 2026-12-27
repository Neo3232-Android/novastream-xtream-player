package com.neo.novastream

import com.neo.novastream.data.SubtitleSearch
import com.neo.novastream.data.WatchTogether
import com.neo.novastream.data.WatchTogetherRoomGuard
import com.neo.novastream.player.CastCredentialGuard
import com.neo.novastream.player.PlayerAuditC
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Audit C: Chromecast credential gate, Watch Together
 * multi-sample clock / host buffering / legacy drop / invite /
 * persistence, adaptive Auto cap, drawer preconnect targets,
 * subtitle fallback+ranking, scrub-thumbnail policy.
 */
class V227AuditCTest {

    // ---- Chromecast credential gate ----

    @Test
    fun xtreamAndQueryCredentialsDetectedRelayTokenNot() {
        assertTrue(
            CastCredentialGuard.isCredentialBearing(
                "http://srv.example:8080/movie/user1/pass1/123.mkv",
            )
        )
        assertTrue(
            CastCredentialGuard.isCredentialBearing(
                "http://srv.example/live/user1/pass1/9.ts",
            )
        )
        assertTrue(
            CastCredentialGuard.isCredentialBearing(
                "http://srv.example/player_api.php" +
                    "?username=u&password=p",
            )
        )
        assertTrue(
            CastCredentialGuard.isCredentialBearing(
                "https://user:pass@srv.example/video.mp4",
            )
        )
        assertTrue(
            CastCredentialGuard.isCredentialBearing(
                "https://cdn.example/v.m3u8?token=abc",
            )
        )
        // The phone-relay token URL is the SAFE route.
        assertFalse(
            CastCredentialGuard.isCredentialBearing(
                "http://192.168.1.9:54321/s/0123456789abcdef01234567/" +
                    "video.mkv",
            )
        )
        assertFalse(
            CastCredentialGuard.isCredentialBearing(
                "https://cdn.example/movies/title.mp4",
            )
        )
    }

    @Test
    fun castRouteNeverSendsCredentialsSilently() {
        val credential =
            "http://srv.example/movie/user1/pass1/123.mp4"
        val relay = "http://192.168.1.9:54321/s/" +
                "0123456789abcdef01234567/video.mp4"
        assertEquals(
            CastCredentialGuard.Route.RELAY,
            CastCredentialGuard.route(credential, relay, false),
        )
        assertEquals(
            CastCredentialGuard.Route.NEEDS_CONSENT,
            CastCredentialGuard.route(credential, "", false),
        )
        assertEquals(
            CastCredentialGuard.Route.DIRECT,
            CastCredentialGuard.route(credential, "", true),
        )
        assertEquals(
            CastCredentialGuard.Route.DIRECT,
            CastCredentialGuard.route(
                "https://cdn.example/title.mp4", "", false,
            ),
        )
        assertEquals(
            CastCredentialGuard.Route.UNSUPPORTED,
            CastCredentialGuard.route(
                "file:///storage/movie.mp4", relay, true,
            ),
        )
        // Aux URLs: credential poster/subtitle omitted.
        assertEquals(
            "",
            CastCredentialGuard.safeAuxUrl(
                "http://srv.example/movie/u/p/poster.jpg",
            ),
        )
        assertEquals(
            "https://image.example/poster.jpg",
            CastCredentialGuard.safeAuxUrl(
                "https://image.example/poster.jpg",
            ),
        )
    }

    // ---- Watch Together clock estimator ----

    @Test
    fun clockEstimatorRecoversOffsetAndRtt() {
        val estimator = WatchTogether.ClockEstimator()
        // Host clock is 5s ahead; 100ms RTT, 10ms turnaround.
        assertTrue(estimator.addSample(1_000L, 6_050L, 6_060L, 1_110L))
        val estimate = estimator.estimate(1_110L)
        assertNotNull(estimate)
        assertEquals(5_000L, estimate!!.offsetMs)
        assertEquals(100L, estimate.rttMs)
        assertEquals(1, estimate.samples)
    }

    @Test
    fun clockEstimatorRejectsBadSamplesAndOutliers() {
        val estimator = WatchTogether.ClockEstimator()
        assertFalse(estimator.addSample(2_000L, 1_000L, 900L, 2_100L))
        // RTT beyond cap.
        assertFalse(estimator.addSample(0L, 10L, 20L, 9_000L))
        repeat(3) { i ->
            val t0 = 10_000L + i * 1_000L
            assertTrue(
                estimator.addSample(
                    t0, t0 + 5_050L, t0 + 5_060L, t0 + 110L,
                )
            )
        }
        // One congested sample with a wild offset: lowest-RTT
        // half must exclude it.
        assertTrue(
            estimator.addSample(20_000L, 31_000L, 31_010L, 24_010L)
        )
        val estimate = estimator.estimate(24_010L)
        assertNotNull(estimate)
        assertEquals(5_000L, estimate!!.offsetMs)
        // Samples expire.
        assertNull(estimator.estimate(24_010L + 61_000L))
    }

    // ---- Watch Together guard: legacy drop + clock authority ----

    private val code = "ABCD-EFGH-JKMN"

    private fun signed(
        keyPair: java.security.KeyPair,
        message: WatchTogether.Message,
    ) = WatchTogether.signMessage(code, message, keyPair)

    @Test
    fun legacyCodesAndUnsignedMessagesDropped() {
        assertFalse(WatchTogether.isJoinableRoomCode("ABCD-2345"))
        assertTrue(WatchTogether.isLegacyRoomCode("ABCD-2345"))
        assertTrue(WatchTogether.isJoinableRoomCode(code))

        val guard = WatchTogetherRoomGuard(
            selfIsHost = false,
            selfMemberId = "selfGuest",
            roomCode = code,
        )
        // Unsigned chat/buffering/hello all dropped now.
        for (kind in listOf("chat", "buffering", "hello", "leave")) {
            assertNull(
                guard.accept(
                    WatchTogether.Message(
                        kind = kind,
                        memberId = "guest1",
                        text = if (kind == "chat") "hi" else "",
                        seq = 1L,
                    )
                )
            )
        }
    }

    @Test
    fun signedBufferingAndPongAuthority() {
        val hostKeys = WatchTogether.newSigningKeyPair()
        val guestKeys = WatchTogether.newSigningKeyPair()
        val identity = WatchTogether.Identity(
            title = "Film", canonicalTitle = "Film", type = "VOD",
        )
        val guard = WatchTogetherRoomGuard(
            selfIsHost = false,
            selfMemberId = "selfGuest",
            roomCode = code,
        )
        // Pong before host pinning: dropped.
        assertNull(
            guard.accept(
                signed(
                    hostKeys,
                    WatchTogether.Message(
                        kind = "pong", memberId = "host1",
                        isHost = true, pingId = 7L,
                        clientSentAtMs = 1_000L,
                        hostReceivedAtMs = 6_050L,
                        sentAtHostMs = 6_060L, seq = 1L,
                    ),
                )
            )
        )
        // Host state pins the host (buffering rides state).
        val state = guard.accept(
            signed(
                hostKeys,
                WatchTogether.Message(
                    kind = "state", memberId = "host1",
                    memberName = "Host", isHost = true,
                    identity = identity, positionMs = 10_000L,
                    playing = false, buffering = true, seq = 2L,
                ),
            )
        )
        assertNotNull(state)
        assertTrue(state!!.message.buffering)
        // Pong from pinned host accepted, fields preserved.
        val pong = guard.accept(
            signed(
                hostKeys,
                WatchTogether.Message(
                    kind = "pong", memberId = "host1",
                    isHost = true, pingId = 7L,
                    clientSentAtMs = 1_000L,
                    hostReceivedAtMs = 6_050L,
                    sentAtHostMs = 6_060L, seq = 3L,
                ),
            )
        )
        assertNotNull(pong)
        assertEquals(7L, pong!!.message.pingId)
        // Pong spoof from a guest: dropped.
        assertNull(
            guard.accept(
                signed(
                    guestKeys,
                    WatchTogether.Message(
                        kind = "pong", memberId = "guest1",
                        isHost = true, pingId = 8L,
                        clientSentAtMs = 1_000L,
                        hostReceivedAtMs = 6_050L,
                        sentAtHostMs = 6_060L, seq = 1L,
                    ),
                )
            )
        )
        // Signed guest buffering accepted.
        assertNotNull(
            guard.accept(
                signed(
                    guestKeys,
                    WatchTogether.Message(
                        kind = "buffering", memberId = "guest1",
                        buffering = true, seq = 2L,
                    ),
                )
            )
        )
        // Ping to a guest (not host): dropped by guest guard.
        assertNull(
            guard.accept(
                signed(
                    guestKeys,
                    WatchTogether.Message(
                        kind = "ping", memberId = "guest1",
                        pingId = 9L, clientSentAtMs = 1_000L,
                        sentAtHostMs = 1_000L, seq = 3L,
                    ),
                )
            )
        )
    }

    @Test
    fun pingAcceptedByHostGuardOnly() {
        val guestKeys = WatchTogether.newSigningKeyPair()
        val hostGuard = WatchTogetherRoomGuard(
            selfIsHost = true,
            selfMemberId = "selfHost",
            roomCode = code,
        )
        val accepted = hostGuard.accept(
            signed(
                guestKeys,
                WatchTogether.Message(
                    kind = "ping", memberId = "guest1",
                    pingId = 11L, clientSentAtMs = 5_000L,
                    sentAtHostMs = 5_000L, seq = 1L,
                ),
            )
        )
        assertNotNull(accepted)
        assertEquals(11L, accepted!!.message.pingId)
    }

    @Test
    fun inviteParseAndPersistedSession() {
        assertEquals(
            code,
            WatchTogether.parseInvite(WatchTogether.inviteText(code, "Film")),
        )
        assertEquals(
            code,
            WatchTogether.parseInvite(
                "join streamora://watch?code=abcd-efgh-jkmn please",
            ),
        )
        assertEquals(code, WatchTogether.parseInvite("abcdefghjkmn"))
        // Legacy codes never parse.
        assertNull(WatchTogether.parseInvite("ABCD-2345"))
        assertNull(WatchTogether.parseInvite("no code here"))

        val now = 1_700_000_000_000L
        val persisted = WatchTogether.PersistedSession(
            code = code, isHost = false,
            memberName = "Guest", savedAtMs = now,
        )
        val decoded = WatchTogether.decodePersistedSession(
            WatchTogether.encodePersistedSession(persisted),
            nowMs = now + 60_000L,
        )
        assertEquals(persisted, decoded)
        // Expired and legacy persisted sessions rejected.
        assertNull(
            WatchTogether.decodePersistedSession(
                WatchTogether.encodePersistedSession(persisted),
                nowMs = now + 25L * 60 * 60 * 1000,
            )
        )
        assertNull(
            WatchTogether.decodePersistedSession(
                WatchTogether.encodePersistedSession(
                    persisted.copy(code = "ABCD-2345"),
                ),
                nowMs = now,
            )
        )
    }

    // ---- Player policies ----

    @Test
    fun adaptiveCapOnlyDataSaverMetered() {
        assertEquals(
            PlayerAuditC.DATA_SAVER_MAX_BITRATE,
            PlayerAuditC.adaptiveCapBitrate(
                dataSaver = true, connected = true, metered = true,
            ),
        )
        assertEquals(
            Int.MAX_VALUE,
            PlayerAuditC.adaptiveCapBitrate(
                dataSaver = true, connected = true, metered = false,
            ),
        )
        assertEquals(
            Int.MAX_VALUE,
            PlayerAuditC.adaptiveCapBitrate(
                dataSaver = false, connected = true, metered = true,
            ),
        )
    }

    @Test
    fun drawerPreconnectOriginsExcludeCurrentAndCap() {
        val origins = PlayerAuditC.drawerPreconnectOrigins(
            currentUrl = "http://main.example:8080/live/u/p/1.ts",
            fallbackUrl = "http://backup.example:8080/live/u/p/1.ts",
            channelUrls = listOf(
                "http://main.example:8080/live/u/p/2.ts",
                "https://m3u.example/ch/1.m3u8?token=x",
                "https://m3u.example/ch/2.m3u8",
                "https://other.example/ch.m3u8",
                "https://third.example/ch.m3u8",
                "https://fourth.example/ch.m3u8",
            ),
        )
        assertEquals(4, origins.size)
        assertEquals("http://backup.example:8080/", origins[0])
        assertFalse(origins.any { "main.example" in it })
        assertFalse(origins.any { "token" in it || "/live/" in it })
    }

    @Test
    fun subtitleRanking() {
        fun result(
            id: String,
            release: String,
            format: String = "srt",
            hi: Boolean = false,
            ai: Boolean = false,
        ) = SubtitleSearch.Result(
            id = id, language = "ar", format = format,
            releaseName = release, hearingImpaired = hi,
            aiGenerated = ai,
            downloadUrl = "https://subs.example/$id.$format",
            bytes = 50_000L,
        )
        val ranked = PlayerAuditC.rankSubtitles(
            results = listOf(
                result("wrong", "Show.S02E04.1080p.WEB-DL"),
                result("hi", "Show.S02E05.1080p.WEB-DL", hi = true),
                result("best", "Show.S02E05.1080p.WEB-DL"),
                result("best", "Show.S02E05.1080p.WEB-DL"),
                result("ass", "Show.S02E05.720p", format = "ass"),
            ),
            season = 2,
            episode = 5,
            streamHint = "Show 1080p web-dl mkv",
        )
        // Duplicate collapsed, exact episode + quality first,
        // wrong episode last.
        assertEquals(4, ranked.size)
        assertEquals("best", ranked[0].id)
        assertEquals("wrong", ranked.last().id)
    }

    @Test
    fun subtitleDelayRoutesAndScrubPolicy() {
        assertEquals(
            PlayerAuditC.SubtitleDelayRoute.EMBEDDED_RENDERER,
            PlayerAuditC.subtitleDelayRoute(false, "ass"),
        )
        assertEquals(
            PlayerAuditC.SubtitleDelayRoute.EMBEDDED_RENDERER,
            PlayerAuditC.subtitleDelayRoute(false, "pgs"),
        )
        assertEquals(
            PlayerAuditC.SubtitleDelayRoute.OVERLAY,
            PlayerAuditC.subtitleDelayRoute(true, "ass"),
        )
        assertEquals(
            PlayerAuditC.SubtitleDelayRoute.NONE,
            PlayerAuditC.subtitleDelayRoute(true, "pgs"),
        )
        // Remote scrub extraction would spend max-1: local only.
        assertFalse(
            PlayerAuditC.scrubThumbnailsAllowed(
                "http://srv.example/movie/u/p/1.mkv",
            )
        )
        assertTrue(
            PlayerAuditC.scrubThumbnailsAllowed(
                "file:///storage/movie.mkv",
            )
        )
        assertEquals(
            60_000L,
            PlayerAuditC.scrubThumbnailBucketMs(62_000L, 3_600_000L),
        )
        assertEquals(
            0L,
            PlayerAuditC.scrubThumbnailBucketMs(62_000L, 0L),
        )
    }
}

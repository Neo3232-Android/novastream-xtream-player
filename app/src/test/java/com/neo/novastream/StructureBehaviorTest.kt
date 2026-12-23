package com.neo.novastream

import com.neo.novastream.data.BridgeRecord
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.BridgeSync
import com.neo.novastream.data.CrossPlatformSync
import com.neo.novastream.data.DownloadEntry
import com.neo.novastream.data.DownloadPacks
import com.neo.novastream.data.StreamFormat
import com.neo.novastream.player.CastGate
import com.neo.novastream.player.CastOwnership
import com.neo.novastream.player.Dlna
import com.neo.novastream.player.DlnaRelay
import com.neo.novastream.player.PlaybackRecovery
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Structure batch behavioral tests: real decisions, not
 * source-text assertions. Cast gate/ownership, download pack
 * resume, player recovery helpers, sync art/protocol safety.
 */
class StructureBehaviorTest {

    @Before fun resetCastGate() = CastGate.resetForTest()

    @Test fun castClaimSupersedesAndStaleReleaseDoesNothing() {
        val a = CastGate.claim(CastOwnership.Owner.DLNA, "movie:1")
        val b = CastGate.claim(CastOwnership.Owner.CHROMECAST, "movie:2")
        assertFalse(CastGate.isCurrent(a))
        assertTrue(CastGate.isCurrent(b))
        assertFalse(CastGate.release(a))
        assertTrue(CastGate.isCurrent(b))
        assertFalse(CastGate.release(null))
        assertTrue(CastGate.release(b))
        assertEquals(CastGate.LocalStart.ALLOW, CastGate.localStart("movie:2"))
    }

    @Test fun castLocalStartDecisions() {
        CastGate.claim(CastOwnership.Owner.PHONE, "movie:1")
        assertEquals(CastGate.LocalStart.ALLOW, CastGate.localStart("movie:9"))
        CastGate.claim(CastOwnership.Owner.DLNA, "movie:1")
        assertEquals(CastGate.LocalStart.ADOPT, CastGate.localStart("movie:1"))
        assertEquals(
            CastGate.LocalStart.BLOCK_DIFFERENT_TITLE,
            CastGate.localStart("movie:9"),
        )
        assertEquals(
            CastGate.LocalStart.ADOPT,
            CastGate.localStart("movie:9", pendingNav = true),
        )
    }

    @Test fun castOwnershipTruthTable() {
        assertEquals(CastOwnership.Owner.PHONE, CastOwnership.owner(false, false))
        assertEquals(CastOwnership.Owner.DLNA, CastOwnership.owner(true, false))
        assertEquals(
            CastOwnership.Owner.CHROMECAST,
            CastOwnership.owner(false, true),
        )
        // Both active: DLNA precedence is pinned behaviour.
        assertEquals(CastOwnership.Owner.DLNA, CastOwnership.owner(true, true))
        assertTrue(
            CastOwnership.mustStopOther(CastOwnership.Owner.DLNA, false, true),
        )
        assertFalse(
            CastOwnership.mustStopOther(CastOwnership.Owner.DLNA, true, false),
        )
        assertTrue(
            CastOwnership.mustStopOther(
                CastOwnership.Owner.CHROMECAST, true, false,
            ),
        )
        assertFalse(
            CastOwnership.mustStopOther(CastOwnership.Owner.PHONE, true, true),
        )
    }

    @Test fun dlnaXmlEscapingAndSsdp() {
        assertEquals(
            "a&amp;b&lt;c&gt;d&quot;e&apos;f",
            Dlna.escapeXml("a&b<c>d\"e'f"),
        )
        val req = Dlna.ssdpSearchRequest()
        assertTrue(req.contains("M-SEARCH"))
        assertTrue(req.contains("ssdp:discover"))
    }

    @Test fun dlnaRelayEbmlVintLengths() {
        assertEquals(1, DlnaRelay.ebmlVintLength(0x80))
        assertEquals(2, DlnaRelay.ebmlVintLength(0x40))
        assertEquals(8, DlnaRelay.ebmlVintLength(0x01))
        assertEquals(8, DlnaRelay.ebmlVintLength(0x00))
    }

    private fun entry(
        resumePositionMs: Long = 0,
        resumeDurationMs: Long = 0,
        resumeUpdatedAt: Long = 0,
        downloadId: Long = 1,
    ) = DownloadEntry(
        downloadId = downloadId,
        profileId = "p1",
        itemId = "42",
        type = ContentType.SERIES,
        fileName = "show.mkv",
        title = "Show S01 E02",
        season = 1,
        episodeNum = 2,
        resumePositionMs = resumePositionMs,
        resumeDurationMs = resumeDurationMs,
        resumeUpdatedAt = resumeUpdatedAt,
    )

    @Test fun downloadPackResumeBoundaries() {
        // Exactly 95% is not finished (strictly greater).
        assertFalse(DownloadPacks.finished(950, 1000))
        assertTrue(DownloadPacks.finished(951, 1000))
        assertFalse(DownloadPacks.finished(10, 0))
        // Entry newer-or-equal wins; older entry loses to Continue.
        assertEquals(
            500L,
            DownloadPacks.resumeFor(
                entry(resumePositionMs = 500, resumeUpdatedAt = 10), 700, 10,
            ),
        )
        assertEquals(
            700L,
            DownloadPacks.resumeFor(
                entry(resumePositionMs = 500, resumeUpdatedAt = 9), 700, 10,
            ),
        )
        // Finished entry resume resets to zero.
        assertEquals(
            0L,
            DownloadPacks.resumeFor(
                entry(
                    resumePositionMs = 990,
                    resumeDurationMs = 1000,
                    resumeUpdatedAt = 10,
                ),
                700, 10,
            ),
        )
        assertEquals(
            2 to 3,
            DownloadPacks.packProgress(
                listOf(entry(downloadId = 1), entry(downloadId = 2),
                    entry(downloadId = 3)),
                setOf(1L, 3L),
            ),
        )
        assertTrue(DownloadPacks.entryIdentity(entry()).contains("42"))
    }

    @Test fun playerRecoveryPureHelpers() {
        assertTrue(PlaybackRecovery.isLocalUrl("file:///x.mkv"))
        assertTrue(PlaybackRecovery.isLocalUrl("content://x"))
        assertFalse(PlaybackRecovery.isLocalUrl("https://h/x.mkv"))
        assertEquals(
            StreamFormat.HLS,
            PlaybackRecovery.liveFormatOf("https://h/live/1.m3u8?x=1"),
        )
        assertEquals(
            StreamFormat.TS,
            PlaybackRecovery.liveFormatOf("https://h/live/1.TS"),
        )
        assertEquals(null, PlaybackRecovery.liveFormatOf("https://h/movie/1.mkv"))
        assertEquals("example.com", PlaybackRecovery.hostOf("https://example.com/a"))
        assertEquals("", PlaybackRecovery.hostOf("not a url"))
        val clean = PlaybackRecovery.sanitizeErrorDetail(
            "failed https://user:pass@host/movie/u/p/1.mkv retry",
        )
        assertFalse(clean.contains("pass"))
        assertFalse(clean.contains("host/movie"))
        assertEquals("", PlaybackRecovery.sanitizeErrorDetail(null))
        assertEquals("", PlaybackRecovery.sanitizeErrorDetail("  "))
    }

    @Test fun syncArtUrlSanitizer() {
        assertEquals(
            "https://img.example.com/poster.jpg",
            BridgeSync.sanitizeArtUrl(
                "https://img.example.com/poster.jpg?token=secret",
            ),
        )
        assertEquals("", BridgeSync.sanitizeArtUrl(""))
        assertEquals("", BridgeSync.sanitizeArtUrl("ftp://img.example.com/p.jpg"))
        assertEquals(
            "",
            BridgeSync.sanitizeArtUrl("https://user:pass@img.example.com/p.jpg"),
        )
        assertEquals(
            "",
            BridgeSync.sanitizeArtUrl("https://host/movie/u/p/1.mkv"),
        )
        assertEquals(
            "",
            BridgeSync.sanitizeArtUrl("https://host/live/1.m3u8"),
        )
    }

    @Test fun syncProtocolDecisionAndMergePreservesUnknown() {
        fun record(protocol: Int) = BridgeRecord(
            id = "r$protocol",
            updatedAt = "2026-12-23T00:00:00Z",
            deviceId = "dev",
            deleted = false,
            data = buildJsonObject {
                put(CrossPlatformSync.KEY_PROTOCOL, protocol)
            },
        )
        assertEquals(
            CrossPlatformSync.ApplyDecision.APPLY,
            CrossPlatformSync.decisionFor(record(CrossPlatformSync.PROTOCOL)),
        )
        assertEquals(
            CrossPlatformSync.ApplyDecision.HOLD_NEWER_PROTOCOL,
            CrossPlatformSync.decisionFor(
                record(CrossPlatformSync.PROTOCOL + 1),
            ),
        )
        val (apply, hold) = CrossPlatformSync.partition(
            mapOf(
                "a" to record(CrossPlatformSync.PROTOCOL),
                "b" to record(CrossPlatformSync.PROTOCOL + 1),
            ),
        )
        assertEquals(setOf("a"), apply.keys)
        assertEquals(setOf("b"), hold.keys)

        val local: JsonObject = buildJsonObject { put("known", "local") }
        val remote: JsonObject = buildJsonObject {
            put("known", "remote")
            put("futureField", "keep-me")
        }
        val merged = CrossPlatformSync.mergePreservingUnknown(
            local, remote, setOf("known"),
        )
        assertEquals("local", merged["known"]?.jsonPrimitive?.content)
        assertEquals("keep-me", merged["futureField"]?.jsonPrimitive?.content)

        val none = CrossPlatformSync.negotiate(emptyList())
        assertEquals(CrossPlatformSync.PROTOCOL, none.commonProtocol)
        assertFalse(none.peerIsNewer)
    }
}

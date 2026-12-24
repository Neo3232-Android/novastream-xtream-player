package com.neo.novastream

import com.neo.novastream.player.Dlna
import com.neo.novastream.player.DlnaRelay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.2.95 phone relay: range slicing, HLS rewrite, LAN pick. */
class DlnaRelayTest {

    @Test fun rangeParsing() {
        assertEquals(
            DlnaRelay.ByteRange(0, 999),
            DlnaRelay.parseRange("bytes=0-999", 10_000),
        )
        assertEquals(
            DlnaRelay.ByteRange(500, 9_999),
            DlnaRelay.parseRange("bytes=500-", 10_000),
        )
        assertEquals(
            DlnaRelay.ByteRange(9_000, 9_999),
            DlnaRelay.parseRange("bytes=-1000", 10_000),
        )
        // End clamped to file size.
        assertEquals(
            DlnaRelay.ByteRange(9_900, 9_999),
            DlnaRelay.parseRange("bytes=9900-99999", 10_000),
        )
        // Beyond EOF signals 416 (start > end).
        val beyond = DlnaRelay.parseRange("bytes=20000-", 10_000)
        assertTrue(beyond != null && beyond.start > beyond.endInclusive)
        assertNull(DlnaRelay.parseRange(null, 10_000))
        assertNull(DlnaRelay.parseRange("bytes=abc", 10_000))
        assertNull(DlnaRelay.parseRange("bytes=0-1", -1))
    }

    @Test fun playlistRewriteThroughRelay() {
        val playlist = """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin"
            #EXTINF:6.0,
            seg1.ts
            #EXTINF:6.0,
            https://cdn.example.com/live/seg2.ts?tok=1
        """.trimIndent()
        val registry = DlnaRelay.SegmentRegistry()
        val out = DlnaRelay.rewritePlaylist(
            playlist,
            "https://server.example.com/live/index.m3u8",
            "http://192.168.1.9:8080/s/abc/seg/",
            registry,
        )
        val lines = out.lines()
        assertTrue(lines[1].contains("/s/abc/seg/"))
        assertTrue(lines[3].startsWith("http://192.168.1.9:8080/s/abc/seg/"))
        assertTrue(lines[5].startsWith("http://192.168.1.9:8080/s/abc/seg/"))
        // Opaque IDs (audit slice 6): no absolute or decodable
        // upstream URL reaches the TV; only the phone registry
        // resolves the ID back.
        assertTrue(!out.contains("server.example.com"))
        assertTrue(!out.contains("cdn.example.com"))
        val id = lines[3].substringAfterLast('/')
        assertEquals(
            "https://server.example.com/live/seg1.ts",
            registry.resolve(id),
        )
        assertNull(registry.resolve("deadbeef"))
    }

    @Test fun lanAddressPicking() {
        assertEquals(
            "192.168.1.9",
            DlnaRelay.pickLanAddress(
                listOf(
                    "tun0" to "10.8.0.2",
                    "rmnet0" to "10.20.30.40",
                    "wlan0" to "192.168.1.9",
                ),
            ),
        )
        assertNull(
            DlnaRelay.pickLanAddress(listOf("wlan0" to "8.8.8.8")),
        )
        assertEquals(
            "192.168.0.5",
            DlnaRelay.pickLanAddress(
                listOf("eth0" to "192.168.0.5"),
            ),
        )
    }

    @Test fun contentFeaturesAndBytes() {
        assertTrue(DlnaRelay.contentFeatures(false).contains("OP=11"))
        assertTrue(DlnaRelay.contentFeatures(true).contains("OP=01"))
        assertTrue(DlnaRelay.contentFeatures(true).contains("PN=MPEG_TS_HD_NA_ISO"))
        assertEquals("1.5 MB", DlnaRelay.humanBytes(1_572_864))
    }

    @Test fun seekTimeDialects() {
        assertEquals("00:00:22", Dlna.formatSeekTimePadded(22_000))
        assertEquals("01:47:54", Dlna.formatSeekTimePadded(6_474_000))
        assertEquals("00:00:00", Dlna.formatSeekTimePadded(-5_000))
    }

    @Test fun byteOffsetAndSeekMoved() {
        // Half the title = half the bytes (Samsung byte seek).
        assertEquals(
            500_000L,
            Dlna.byteOffsetFor(3_000_000L, 6_000_000L, 1_000_000L),
        )
        assertEquals(-1L, Dlna.byteOffsetFor(1_000L, 0L, 1_000_000L))
        // +10s that never moved must NOT verify (v1.2.96 bug:
        // nearness alone false-positived).
        assertTrue(!Dlna.seekMoved(12_000L, 22_000L, 12_500L, 6_474_000L))
        assertTrue(Dlna.seekMoved(12_000L, 22_000L, 21_000L, 6_474_000L))
        assertTrue(Dlna.seekMoved(22_000L, 12_000L, 13_000L, 6_474_000L))
        // Big resume jump landing near target verifies.
        assertTrue(
            Dlna.seekMoved(0L, 3_600_000L, 3_590_000L, 6_474_000L),
        )
        assertTrue(
            !Dlna.seekMoved(0L, 3_600_000L, 5_000L, 6_474_000L),
        )
    }

    @Test fun advertisedOpUpgradedToTimeAndByte() {
        val sink = listOf(
            "http-get:*:video/x-mkv:DLNA.ORG_OP=01;DLNA.ORG_CI=0",
        )
        val chosen = Dlna.chooseProtocolInfo(
            sink, "http://phone/s/t/video.mkv", "mkv",
        )
        assertTrue(chosen.contains("DLNA.ORG_OP=11"))
        val didl = Dlna.didlMetadata(
            "http://phone/s/t/video.mkv", "mkv", "Hershey", "",
            durationMs = 6_474_000L, sizeBytes = 1_847_000_000L,
        )
        assertTrue(didl.contains("size=\"1847000000\""))
        assertTrue(didl.contains("bitrate=\""))
    }

    @Test fun castLifecycleExternalStopGuards() {
        // Terminal vs live transport classification.
        assertTrue(DlnaRelay.isTerminalTransport("STOPPED"))
        assertTrue(DlnaRelay.isTerminalTransport("NO_MEDIA_PRESENT"))
        assertTrue(DlnaRelay.isLiveTransport("PLAYING"))
        assertTrue(DlnaRelay.isLiveTransport("PAUSED_PLAYBACK"))
        assertTrue(DlnaRelay.isLiveTransport("TRANSITIONING"))
        // IDLE (no cast): never an external stop.
        assertTrue(
            !DlnaRelay.externalStopConfirmed("STOPPED", 5),
        )
        // STARTING cast: TV may report STOPPED while it loads;
        // must not be mistaken for a quit on the TV.
        DlnaRelay.attachCast(
            Dlna.Device("TV", "http://192.168.1.13/d.xml", "", ""),
            "Hershey",
        )
        assertTrue(
            DlnaRelay.castState == DlnaRelay.CastState.STARTING,
        )
        assertTrue(
            !DlnaRelay.externalStopConfirmed(
                "STOPPED", 5,
                DlnaRelay.castStartedAtMs + 60_000L,
            ),
        )
        // LIVE + two terminal polls + guards passed = quit.
        DlnaRelay.markCastLive()
        val later = DlnaRelay.castStartedAtMs + 60_000L
        assertTrue(
            !DlnaRelay.externalStopConfirmed("STOPPED", 1, later),
        )
        assertTrue(
            DlnaRelay.externalStopConfirmed("STOPPED", 2, later),
        )
        assertTrue(
            !DlnaRelay.externalStopConfirmed("PLAYING", 2, later),
        )
        // A recent seek (clip restart rebuffer) blocks it.
        DlnaRelay.noteSeekActivity()
        assertTrue(
            !DlnaRelay.externalStopConfirmed(
                "STOPPED", 2, System.currentTimeMillis(),
            ),
        )
        // Ended spot preserved across stop for phone resume.
        DlnaRelay.lastPositionMs = 123_456L
        DlnaRelay.lastDurationMs = 6_474_000L
        DlnaRelay.stop(preserveEnded = true)
        assertTrue(DlnaRelay.castState == DlnaRelay.CastState.IDLE)
        assertTrue(DlnaRelay.castDevice == null)
        assertTrue(DlnaRelay.endedTitle == "Hershey")
        assertTrue(DlnaRelay.endedPositionMs == 123_456L)
    }

    @Test fun mkvClusterTimestampParsing() {
        // Cluster ID + size vint(0x84 = 4) + Timestamp E7 82 0E10
        // (3600ms at default 1ms scale).
        val bytes = byteArrayOf(
            0x1F, 0x43, 0xB6.toByte(), 0x75, 0x84.toByte(),
            0xE7.toByte(), 0x82.toByte(), 0x0E, 0x10,
        )
        assertEquals(0, DlnaRelay.findClusterOffset(bytes))
        assertEquals(
            3_600L, DlnaRelay.parseClusterTimestampMs(bytes, 0),
        )
        assertEquals(-1, DlnaRelay.findClusterOffset(byteArrayOf(1, 2)))
        // TimestampScale element 2AD7B1 83 0F4240 = 1_000_000 ns.
        val header = byteArrayOf(
            0x2A, 0xD7.toByte(), 0xB1.toByte(), 0x83.toByte(),
            0x0F, 0x42, 0x40,
        )
        assertEquals(
            1_000_000L, DlnaRelay.parseTimestampScaleNs(header),
        )
        assertEquals(
            1_000_000L,
            DlnaRelay.parseTimestampScaleNs(byteArrayOf(0)),
        )
    }
}

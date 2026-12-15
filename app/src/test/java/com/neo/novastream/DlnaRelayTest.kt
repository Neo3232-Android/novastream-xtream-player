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
        val out = DlnaRelay.rewritePlaylist(
            playlist,
            "https://server.example.com/live/index.m3u8",
            "http://192.168.1.9:8080/s/abc/seg/",
        )
        val lines = out.lines()
        assertTrue(lines[1].contains("/s/abc/seg/"))
        assertTrue(lines[3].startsWith("http://192.168.1.9:8080/s/abc/seg/"))
        assertTrue(lines[5].startsWith("http://192.168.1.9:8080/s/abc/seg/"))
        // Round-trip: segment decodes back to the absolute URL.
        val encoded = lines[3].substringAfterLast('/')
        assertEquals(
            "https://server.example.com/live/seg1.ts",
            DlnaRelay.decodeSegmentUrl(encoded),
        )
        assertNull(DlnaRelay.decodeSegmentUrl("!!!not-base64!!!"))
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
        assertTrue(DlnaRelay.contentFeatures(false).contains("OP=01"))
        assertTrue(DlnaRelay.contentFeatures(true).contains("OP=00"))
        assertEquals("1.5 MB", DlnaRelay.humanBytes(1_572_864))
    }

    @Test fun seekTimeDialects() {
        // Samsung 7 Series rejected plain REL_TIME (HTTP 500);
        // seekRobust tries the padded dialect first.
        assertEquals("00:00:22", Dlna.formatSeekTimePadded(22_000))
        assertEquals("01:47:54", Dlna.formatSeekTimePadded(6_474_000))
        assertEquals("00:00:00", Dlna.formatSeekTimePadded(-5_000))
    }
}

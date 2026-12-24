package com.neo.novastream

import com.neo.novastream.player.Dlna
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** DLNA live: Samsung rejects HLS metadata (HTTP 500). */
class DlnaLiveTest {
    @Test fun liveXtreamHlsBecomesTsForDlna() {
        val (url, ext) = Dlna.liveTarget(
            "http://s.example/live/u/p/123.m3u8?x=1", "m3u8", true,
        )
        assertEquals("http://s.example/live/u/p/123.ts?x=1", url)
        assertEquals("ts", ext)
        assertEquals(
            "video/mp2t", Dlna.mimeFor("http://phone/s/t/video.ts", ext),
        )
        assertTrue(
            Dlna.protocolInfoFor(url, ext, isLive = true)
                .contains("video/mp2t"),
        )
    }

    @Test fun vodAndGenericHlsUnchanged() {
        assertEquals(
            "http://s.example/movie/u/p/1.m3u8" to "m3u8",
            Dlna.liveTarget(
                "http://s.example/movie/u/p/1.m3u8", "m3u8", false,
            ),
        )
        assertEquals(
            "http://s.example/hls/index.m3u8" to "m3u8",
            Dlna.liveTarget(
                "http://s.example/hls/index.m3u8", "m3u8", true,
            ),
        )
    }

    @Test fun liveDidlClassAndWarning() {
        val didl = Dlna.didlMetadata(
            "http://phone/s/t/video.ts", "ts", "Channel", "",
            isLive = true,
        )
        assertTrue(didl.contains("object.item.videoItem<"))
        assertTrue(!didl.contains("videoItem.movie"))
        assertEquals(
            "Live channels are sent to Samsung as TS for DLNA.",
            Dlna.formatWarning(
                "http://s.example/live/u/p/1.m3u8", "m3u8", true,
            ),
        )
    }

    @Test fun sinkHlsAliasesMatched() {
        val sink = listOf(
            "http-get:*:application/vnd.apple.mpegurl:DLNA.ORG_OP=00",
        )
        assertTrue(
            Dlna.chooseProtocolInfo(
                sink, "http://phone/s/t/video.m3u8", "m3u8",
                isLive = true,
            ).contains("apple.mpegurl"),
        )
    }
}

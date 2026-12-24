package com.neo.novastream

import com.neo.novastream.player.Dlna
import com.neo.novastream.player.DlnaRelay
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

    @Test fun liveLooksLikeFiniteFile() {
        // Samsung HEADs first: length 0 / chunked endless
        // read as an empty stream and error (v1.2.242 verdict).
        assertTrue(Dlna.LIVE_DLNA_LENGTH in 1 until 2_147_483_648L)
        assertEquals(0L, Dlna.LIVE_DLNA_LENGTH % 188L)
        val didl = Dlna.didlMetadata(
            "http://phone/s/t/video.ts", "ts", "Channel", "",
            isLive = true,
        )
        assertTrue(didl.contains("size=\"${Dlna.LIVE_DLNA_LENGTH}\""))
        assertTrue(didl.contains("duration=\"4:00:00.000\""))
        assertTrue(didl.contains("DLNA.ORG_PN=MPEG_TS_HD_NA_ISO"))
        assertTrue(didl.contains("DLNA.ORG_OP=01"))
    }

    @Test fun liveRangeStartWrapsAtAdvertisedEnd() {
        assertEquals(0L, DlnaRelay.liveRangeStart(null))
        assertEquals(0L, DlnaRelay.liveRangeStart("bytes=0-"))
        assertEquals(1234L, DlnaRelay.liveRangeStart("bytes=1234-9999"))
        assertEquals(
            0L,
            DlnaRelay.liveRangeStart(
                "bytes=${Dlna.LIVE_DLNA_LENGTH}-",
            ),
        )
        assertEquals(0L, DlnaRelay.liveRangeStart("bytes=-500"))
    }

    @Test fun soapFaultDetailParsed() {
        val xml = "<s:Fault><faultstring>UPnPError</faultstring>" +
            "<detail><UPnPError><errorCode>714</errorCode>" +
            "<errorDescription>Illegal MIME-type" +
            "</errorDescription></UPnPError></detail></s:Fault>"
        assertEquals("714 Illegal MIME-type", Dlna.parseSoapFault(xml))
        assertEquals("", Dlna.parseSoapFault("<ok/>"))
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

    @Test fun learnedLiveDialectTriedFirst() {
        val variants = listOf("a", "b", "c")
        assertEquals(
            listOf("b", "a", "c"),
            Dlna.orderLiveVariants(variants, "b"),
        )
        assertEquals(
            variants, Dlna.orderLiveVariants(variants, null),
        )
        assertEquals(
            variants, Dlna.orderLiveVariants(variants, "x"),
        )
    }
}

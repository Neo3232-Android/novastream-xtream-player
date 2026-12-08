package com.neo.novastream

import com.neo.novastream.data.BufferProfile
import com.neo.novastream.data.CachingDns
import com.neo.novastream.data.PlaybackTuning
import okhttp3.Dns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class PlaybackNetTest {
    @Test fun tuningStartsFastThenBuffersDeep() {
        val d = PlaybackTuning.forProfile(BufferProfile.DEFAULT)
        assertTrue(d.bufferForPlaybackMs <= 1_000)
        assertTrue(d.maxBufferMs >= 60_000)
        assertTrue(PlaybackTuning.forProfile(BufferProfile.LOW).bufferForPlaybackMs < d.bufferForPlaybackMs)
        assertTrue(PlaybackTuning.forProfile(BufferProfile.HIGH).maxBufferMs > d.maxBufferMs)
    }

    @Test fun originStripsCredentialsPath() {
        assertEquals(
            "http://example.com:8080/",
            PlaybackTuning.originOf("http://example.com:8080/movie/user/pass/123.mp4"),
        )
        assertNull(PlaybackTuning.originOf("not a url"))
    }

    @Test fun dnsCacheHitsWithinTtl() {
        var calls = 0
        var now = 0L
        val addr = InetAddress.getByName("127.0.0.1")
        val dns = CachingDns(Dns { calls++; listOf(addr) }, ttlMs = 1_000) { now }
        dns.lookup("example.com"); dns.lookup("example.com")
        assertEquals(1, calls)
        now = 2_000
        dns.lookup("example.com")
        assertEquals(2, calls)
    }
}

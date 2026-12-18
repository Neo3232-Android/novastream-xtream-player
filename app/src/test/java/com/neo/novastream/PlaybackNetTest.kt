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
        // Fast first frame + fast stall recovery, deep ahead
        // buffer, and a real back buffer for seek-back.
        assertEquals(500, d.bufferForPlaybackMs)
        assertEquals(1_600, d.bufferForPlaybackAfterRebufferMs)
        assertEquals(30_000, d.backBufferMs)
        assertTrue(d.maxBufferMs >= 60_000)
        assertTrue(PlaybackTuning.forProfile(BufferProfile.LOW).bufferForPlaybackMs < d.bufferForPlaybackMs)
        assertTrue(PlaybackTuning.forProfile(BufferProfile.HIGH).maxBufferMs > d.maxBufferMs)
        assertTrue(
            PlaybackTuning.forProfile(BufferProfile.HIGH).backBufferMs >
                d.backBufferMs
        )
    }

    @Test fun mimeTypeUsesPathSuffixOnly() {
        assertEquals(
            "video/x-matroska",
            PlaybackTuning.mimeTypeFor(
                "http://example.com/movie/u/p/123.mkv?token=.ts"
            ),
        )
        assertEquals(
            "application/x-mpegURL",
            PlaybackTuning.mimeTypeFor(
                "http://example.com/live/u/p/42.M3U8"
            ),
        )
        assertEquals(
            "video/mp2t",
            PlaybackTuning.mimeTypeFor(
                "http://example.com/live/u/p/42.ts?x=.mkv"
            ),
        )
        assertEquals(
            "video/mp4",
            PlaybackTuning.mimeTypeFor("file:///downloads/episode.mp4"),
        )
        // Extension only in the query must not force a source type.
        assertNull(
            PlaybackTuning.mimeTypeFor(
                "http://example.com/movie/u/p/123?file=.ts"
            )
        )
        assertNull(PlaybackTuning.mimeTypeFor("http://example.com/movie/u/p/123"))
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

class GenreFilterTest {
    private fun item(name: String, genre: String, rating: Double = 0.0) =
        com.neo.novastream.data.StreamItem(
            id = name, name = name,
            type = com.neo.novastream.data.ContentType.VOD,
            genre = genre, rating = rating,
        )

    @org.junit.Test fun splitAndMatchMultiGenre() {
        val q = com.neo.novastream.data.CatalogQuery
        org.junit.Assert.assertEquals(
            listOf("Drama", "Thriller"), q.splitGenres("Drama / Thriller"))
        val items = listOf(
            item("A", "Drama / Thriller", 7.0),
            item("B", "Comedy", 9.0),
            item("C", "Melodrama", 8.0),
            item("D", "Science Fiction", 6.0),
        )
        org.junit.Assert.assertEquals(
            listOf("A"), q.byGenre(items, "Drama", false).map { it.name })
        org.junit.Assert.assertEquals(
            listOf("D"), q.byGenre(items, "Sci-Fi", false).map { it.name })
    }

    @org.junit.Test fun sciFiAliasesAndCategoryFallback() {
        val q = com.neo.novastream.data.CatalogQuery
        val items = listOf(
            item("A", "Sci-Fi & Fantasy"),
            item("B", "خيال علمي"),
            item("C", "").copy(categoryId = "9"),
            item("D", "Comedy").copy(categoryId = "8"),
        )
        val cats = mapOf("9" to "EN | Sci-Fi Series", "8" to "EN | Comedy")
        org.junit.Assert.assertEquals(
            setOf("A", "B", "C"),
            q.byGenre(items, "Science Fiction", false, cats).map { it.name }.toSet(),
        )
        org.junit.Assert.assertEquals(
            setOf("A"),
            q.byGenre(items, "Fantasy", false, cats).map { it.name }.toSet(),
        )
    }
}

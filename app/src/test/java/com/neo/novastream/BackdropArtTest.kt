package com.neo.novastream

import com.neo.novastream.data.BackdropArt
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.StreamItem
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.2.25: wide backdrop fallback, no hero bars / black hero. */
class BackdropArtTest {

    private val search = JsonUtil.json.parseToJsonElement(
        """
        {"metas":[
          {"name":"Insidious","releaseInfo":"2011",
           "background":"https://image.tmdb.org/t/p/original/abc.jpg",
           "poster":"https://image.tmdb.org/t/p/w500/def.jpg"},
          {"name":"Insidious","releaseInfo":"2023",
           "background":"https://image.tmdb.org/t/p/original/xyz.jpg",
           "poster":"https://image.tmdb.org/t/p/w500/xyz.jpg"}
        ]}
        """.trimIndent()
    ) as JsonObject

    @Test
    fun `matches exact title year and downscales backdrop`() {
        val art = BackdropArt.matchArt(search, "Insidious 2010", 2011)!!
        assertEquals("https://image.tmdb.org/t/p/w1280/abc.jpg", art.backdrop)
        assertEquals("https://image.tmdb.org/t/p/w500/def.jpg", art.poster)
    }

    @Test
    fun `no match for wrong year`() {
        assertNull(BackdropArt.matchArt(search, "Insidious", 1999))
    }

    @Test
    fun `grid fallback prefers poster then wide art`() {
        val art = BackdropArt.Art(
            backdrop = "https://img/backdrop.jpg",
            poster = "https://img/poster.jpg",
        )
        assertEquals(
            "https://img/poster.jpg",
            BackdropArt.fallbackUrl(art, "https://img/server.jpg"),
        )
        assertEquals(
            "https://img/server.jpg",
            BackdropArt.fallbackUrl(
                art,
                "https://img/server.jpg",
                setOf("https://img/poster.jpg"),
            ),
        )
        assertEquals(
            "https://img/backdrop.jpg",
            BackdropArt.fallbackUrl(
                art,
                "https://img/server.jpg",
                setOf(
                    "https://img/poster.jpg",
                    "https://img/server.jpg",
                ),
            ),
        )
        assertEquals(
            "",
            BackdropArt.fallbackUrl(
                art,
                failedUrls = setOf(
                    "https://img/poster.jpg",
                    "https://img/backdrop.jpg",
                ),
            ),
        )
    }

    @Test
    fun `detail cache reused when grid year unknown`() {
        val item = StreamItem(
            id = "1",
            name = "True Love in Disguise",
            type = ContentType.SERIES,
        )
        val entries = mapOf(
            "art4|SERIES|true love in disguise|2026" to
                "https://img/backdrop.jpg\nhttps://img/poster.jpg",
        )
        assertEquals(
            "https://img/poster.jpg",
            BackdropArt.selectCachedArt(entries, item).poster,
        )
    }

    @Test
    fun `ambiguous year variants are not guessed`() {
        val item = StreamItem(
            id = "1",
            name = "Insidious",
            type = ContentType.VOD,
        )
        val entries = mapOf(
            "art4|VOD|insidious|2011" to
                "https://img/a-back.jpg\nhttps://img/a.jpg",
            "art4|VOD|insidious|2023" to
                "https://img/b-back.jpg\nhttps://img/b.jpg",
        )
        assertEquals(
            BackdropArt.Art(),
            BackdropArt.selectCachedArt(entries, item),
        )
    }

    @Test
    fun `known year does not reuse another year cache`() {
        val item = StreamItem(
            id = "1",
            name = "Insidious",
            type = ContentType.VOD,
            releaseDate = "2023-01-01",
        )
        val entries = mapOf(
            "art4|VOD|insidious|2011" to
                "https://img/a-back.jpg\nhttps://img/a.jpg",
        )
        assertEquals(
            BackdropArt.Art(),
            BackdropArt.selectCachedArt(entries, item),
        )
    }

    @Test
    fun `arabic title searches raw and matches arabic meta`() {
        assertEquals("سر الحنين", BackdropArt.searchQueries("سر الحنين مدبلج").first())
        val arabic = JsonUtil.json.parseToJsonElement(
            """{"metas":[{"name":"سر الحنين","poster":"https://img/ar.jpg"}]}"""
        ) as JsonObject
        assertEquals(
            "https://img/ar.jpg",
            BackdropArt.matchArt(arabic, "سر الحنين مدبلج", null)?.poster,
        )
    }

    @Test
    fun `canonical meta art parses poster and backdrop`() {
        val root = JsonUtil.json.parseToJsonElement(
            """{"meta":{"name":"Harry Potter",
               "background":"https://image.tmdb.org/t/p/original/back.jpg",
               "poster":"https://image.tmdb.org/t/p/w500/poster.jpg"}}"""
        ) as JsonObject
        val art = BackdropArt.parseMetaArt(root)!!
        assertEquals(
            "https://image.tmdb.org/t/p/w1280/back.jpg",
            art.backdrop,
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w500/poster.jpg",
            art.poster,
        )
    }

    @Test
    fun `canonical identity keys art and stale art3 is ignored`() {
        val series = StreamItem(
            id = "1", name = "Harry Potter",
            type = ContentType.SERIES,
            canonicalId = "tmdb:tv:224377",
        )
        val movie = StreamItem(
            id = "2", name = "Harry Potter",
            type = ContentType.SERIES,
            canonicalId = "tmdb:movie:671",
        )
        assertTrue(
            BackdropArt.cacheKey(series) !=
                BackdropArt.cacheKey(movie)
        )
        val stale = mapOf(
            "art3|SERIES|harry potter|" to
                "https://img/movie-back.jpg\nhttps://img/deathly.jpg",
        )
        assertEquals(
            BackdropArt.Art(),
            BackdropArt.selectCachedArt(stale, series),
        )
        // Canonical item never reuses another identity variant.
        val otherIdentity = mapOf(
            BackdropArt.cacheKey(movie) to
                "https://img/movie-back.jpg\nhttps://img/deathly.jpg",
        )
        assertEquals(
            BackdropArt.Art(),
            BackdropArt.selectCachedArt(otherIdentity, series),
        )
    }

    @Test
    fun `meta art rejects type and id mismatch`() {
        val movieMeta = JsonUtil.json.parseToJsonElement(
            """{"meta":{"id":"tmdb:671","type":"movie",
               "name":"Harry Potter",
               "poster":"https://img/deathly.jpg"}}"""
        ) as JsonObject
        assertNull(
            BackdropArt.parseMetaArt(
                movieMeta, "series", "tmdb:224377",
            )
        )
        val seriesMeta = JsonUtil.json.parseToJsonElement(
            """{"meta":{"id":"tmdb:224377","type":"series",
               "name":"Harry Potter",
               "poster":"https://img/hbo.jpg"}}"""
        ) as JsonObject
        assertEquals(
            "https://img/hbo.jpg",
            BackdropArt.parseMetaArt(
                seriesMeta, "series", "tmdb:224377",
            )?.poster,
        )
    }

    @Test
    fun `search art rejects wrong type and remake guessing`() {
        val mixed = JsonUtil.json.parseToJsonElement(
            """{"metas":[
              {"name":"Harry Potter","type":"movie",
               "releaseInfo":"2001",
               "poster":"https://img/movie.jpg"},
              {"name":"Harry Potter","type":"series",
               "releaseInfo":"2027",
               "poster":"https://img/hbo.jpg"}
            ]}"""
        ) as JsonObject
        assertEquals(
            "https://img/hbo.jpg",
            BackdropArt.matchArt(
                mixed, "Harry Potter", null, "series",
            )?.poster,
        )
        val remakes = JsonUtil.json.parseToJsonElement(
            """{"metas":[
              {"name":"Dune","type":"movie","releaseInfo":"1984",
               "poster":"https://img/old.jpg"},
              {"name":"Dune","type":"movie","releaseInfo":"2021",
               "poster":"https://img/new.jpg"}
            ]}"""
        ) as JsonObject
        assertNull(
            BackdropArt.matchArt(remakes, "Dune", null, "movie")
        )
    }

    @Test
    fun `transient failure is not cached as miss`() {
        assertNull(
            BackdropArt.cacheValueFor(
                BackdropArt.FetchResult.TransientFailure,
                today = 100L,
            )
        )
        assertEquals(
            "!100",
            BackdropArt.cacheValueFor(
                BackdropArt.FetchResult.Miss,
                today = 100L,
            ),
        )
        assertEquals(
            "https://img/back.jpg\nhttps://img/poster.jpg",
            BackdropArt.cacheValueFor(
                BackdropArt.FetchResult.Found(
                    BackdropArt.Art(
                        backdrop = "https://img/back.jpg",
                        poster = "https://img/poster.jpg",
                    )
                ),
                today = 100L,
            ),
        )
    }
}

package com.neo.novastream

import com.neo.novastream.data.BackdropArt
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.StreamItem
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
            "art3|SERIES|true love in disguise|2026" to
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
            "art3|VOD|insidious|2011" to
                "https://img/a-back.jpg\nhttps://img/a.jpg",
            "art3|VOD|insidious|2023" to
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
            "art3|VOD|insidious|2011" to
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

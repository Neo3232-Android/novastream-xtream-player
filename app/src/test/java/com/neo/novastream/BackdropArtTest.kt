package com.neo.novastream

import com.neo.novastream.data.ArtRecords
import com.neo.novastream.data.BackdropArt
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.IdentityMetadata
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
    fun `legacy cache seeds only its own identity`() {
        // Batch 5/6 migration: the retired 600-entry map
        // seeds ArtRecords once. Canonical identity is part
        // of the legacy key, so franchise movie art can never
        // seed the series record sharing its name, and stale
        // pre-art4 keys never match.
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
            ArtRecords.legacyCacheKey(series) !=
                ArtRecords.legacyCacheKey(movie)
        )
        val legacy = mapOf(
            ArtRecords.legacyCacheKey(movie) to
                "https://img/movie-back.jpg\n" +
                "https://img/deathly.jpg",
            "art3|SERIES|harry potter|" to
                "https://img/movie-back.jpg\n" +
                "https://img/deathly.jpg",
        )
        assertNull(ArtRecords.legacyArt(legacy, series))
        assertEquals(
            "https://img/deathly.jpg",
            ArtRecords.legacyArt(legacy, movie)?.poster,
        )
        // A legacy miss never seeds.
        val miss = mapOf(
            ArtRecords.legacyCacheKey(series) to "!100",
        )
        assertNull(ArtRecords.legacyArt(miss, series))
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
    fun `transient failure is not a miss`() {
        // Batch 5/6 unified fetch: art outcome is a miss
        // only when a source actually answered; all-
        // transient stays transient (nothing recorded).
        assertEquals(
            BackdropArt.FetchResult.TransientFailure,
            IdentityMetadata.artOutcome(null, false),
        )
        assertEquals(
            BackdropArt.FetchResult.Miss,
            IdentityMetadata.artOutcome(null, true),
        )
        assertEquals(
            BackdropArt.FetchResult.Miss,
            IdentityMetadata.artOutcome(BackdropArt.Art(), true),
        )
        val found = IdentityMetadata.artOutcome(
            BackdropArt.Art(poster = "https://img/p.jpg"),
            false,
        )
        assertTrue(found is BackdropArt.FetchResult.Found)
    }
}

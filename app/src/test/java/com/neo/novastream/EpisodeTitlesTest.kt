package com.neo.novastream

import com.neo.novastream.data.ContentType
import com.neo.novastream.data.EpisodeTitles
import com.neo.novastream.data.StreamItem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeTitlesTest {

    @Test
    fun `placeholder titles need a real title`() {
        assertTrue(EpisodeTitles.needsTitle("S01E03"))
        assertTrue(EpisodeTitles.needsTitle("s1 e3"))
        assertTrue(EpisodeTitles.needsTitle("1x03"))
        assertTrue(EpisodeTitles.needsTitle("E3"))
        assertTrue(EpisodeTitles.needsTitle("Episode 3"))
        assertTrue(EpisodeTitles.needsTitle(""))
        assertTrue(
            EpisodeTitles.needsTitle(
                "The.Lord.of.the.Rings.The.Rings.of.Power.S01E01",
            ),
        )
    }

    @Test
    fun `real titles are kept`() {
        assertFalse(EpisodeTitles.needsTitle("Adar"))
        assertFalse(EpisodeTitles.needsTitle("A Shadow of the Past"))
        assertFalse(EpisodeTitles.needsTitle("Winning a Battle, Losing the War"))
        assertFalse(EpisodeTitles.needsTitle("Dr. No"))
    }

    @Test
    fun `dotted filename display wraps as words`() {
        assertEquals(
            "The Lord of the Rings The Rings of Power",
            EpisodeTitles.displayTitle(
                "The.Lord.of.the.Rings.The.Rings.of.Power.S01E01",
            ),
        )
        assertEquals("Adar", EpisodeTitles.displayTitle("Adar"))
        assertEquals(
            "A Shadow of the Past",
            EpisodeTitles.displayTitle("A Shadow of the Past"),
        )
    }

    @Test
    fun `tvmaze episodes parse to season number titles`() {
        val root = Json.parseToJsonElement(
            """
            [
              {"season":1,"number":1,"name":"A Shadow of the Past"},
              {"season":1,"number":2,"name":"Adrift"},
              {"season":1,"number":3,"name":"Adar"},
              {"season":0,"number":1,"name":"Special"}
            ]
            """.trimIndent(),
        ) as JsonArray
        val titles = EpisodeTitles.parseTvmazeEpisodes(root)
        assertEquals("A Shadow of the Past", titles[1 to 1])
        assertEquals("Adrift", titles[1 to 2])
        assertEquals("Adar", titles[1 to 3])
    }

    @Test
    fun `meta videos parse and skip season zero specials`() {
        val root = Json.parseToJsonElement(
            """
            {"meta":{"videos":[
              {"season":0,"episode":1,"name":"Featurette"},
              {"season":1,"episode":3,"name":"Adar"},
              {"season":1,"number":4,"title":"The Great Wave"}
            ]}}
            """.trimIndent(),
        ) as JsonObject
        val titles = EpisodeTitles.parseMetaVideos(root)
        assertEquals("Adar", titles[1 to 3])
        assertEquals("The Great Wave", titles[1 to 4])
        assertFalse(titles.containsKey(0 to 1))
    }

    @Test
    fun `canonical meta description and episode overviews parse`() {
        val root = Json.parseToJsonElement(
            """
            {"meta":{"id":"tmdb:224377","type":"series",
              "name":"Harry Potter",
              "description":"A young wizard begins school.",
              "videos":[
                {"season":1,"episode":1,"name":"Chapter One",
                 "overview":"Harry receives his letter.",
                 "thumbnail":"https://img/e1.jpg"},
                {"season":1,"episode":2,"name":"Chapter Two",
                 "description":"The journey to Hogwarts."}
              ]}}
            """.trimIndent(),
        ) as JsonObject
        val meta = EpisodeTitles.parseTitleMeta(
            root, "series", "tmdb:224377",
        )
        assertEquals(
            "A young wizard begins school.", meta.description,
        )
        assertEquals(
            "Harry receives his letter.",
            meta.episodes[1 to 1]?.overview,
        )
        assertEquals(
            "The journey to Hogwarts.",
            meta.episodes[1 to 2]?.overview,
        )
        // Wrong identity never supplies description text.
        assertEquals(
            "",
            EpisodeTitles.parseTitleMeta(
                root, "movie", "tmdb:671",
            ).description,
        )
    }

    @Test
    fun `canonical art parsed as episode still fallback`() {
        // Harry Potter S1E1: no episode still in any source,
        // E2 had one. Canonical backdrop/poster must be
        // available so E1 never shows the plain placeholder.
        val root = Json.parseToJsonElement(
            """
            {"meta":{"id":"tmdb:224377","type":"series",
              "name":"Harry Potter",
              "background":"https://img/hbo-back.jpg",
              "poster":"https://img/hbo-poster.jpg",
              "videos":[
                {"season":1,"episode":1,"name":"Chapter One"},
                {"season":1,"episode":2,"name":"Chapter Two",
                 "thumbnail":"https://img/e2.jpg"}
              ]}}
            """.trimIndent(),
        ) as JsonObject
        val meta = EpisodeTitles.parseTitleMeta(
            root, "series", "tmdb:224377",
        )
        assertEquals("https://img/hbo-back.jpg", meta.backdrop)
        assertEquals("https://img/hbo-poster.jpg", meta.poster)
        assertEquals("", meta.episodes[1 to 1]?.still)
        assertEquals(
            "https://img/e2.jpg", meta.episodes[1 to 2]?.still,
        )
        // Merge fills art blanks from later sources.
        val merged = EpisodeTitles.mergeTitleMeta(
            EpisodeTitles.TitleMeta(description = "D"),
            meta,
        )
        assertEquals("https://img/hbo-back.jpg", merged.backdrop)
    }

    @Test
    fun `tvmaze summary html strips to overview`() {
        val root = Json.parseToJsonElement(
            """
            [{"season":1,"number":1,"name":"Chapter One",
              "summary":"<p>Harry &amp; Hagrid<br>travel.</p>"}]
            """.trimIndent(),
        ) as JsonArray
        assertEquals(
            "Harry & Hagrid travel.",
            EpisodeTitles.parseTvmazeEpisodeMeta(root)[1 to 1]
                ?.overview,
        )
    }

    @Test
    fun `description choice identity then language fallback`() {
        // Canonical English beats provider movie plot.
        assertEquals(
            "HBO series overview.",
            EpisodeTitles.chooseDescription(
                provider = "Movie franchise plot.",
                fetched = "HBO series overview.",
                arabic = false,
            ),
        )
        // Arabic provider plot wins in Arabic UI.
        assertEquals(
            "وصف عربي للمسلسل",
            EpisodeTitles.chooseDescription(
                provider = "وصف عربي للمسلسل",
                fetched = "English overview.",
                arabic = true,
            ),
        )
        // Arabic missing: English fallback, never blank.
        assertEquals(
            "English overview.",
            EpisodeTitles.chooseDescription(
                provider = "",
                fetched = "English overview.",
                arabic = true,
            ),
        )
        // Provider fallback when canonical has nothing.
        assertEquals(
            "Provider plot.",
            EpisodeTitles.chooseDescription(
                provider = "Provider plot.",
                fetched = "",
                arabic = false,
            ),
        )
    }

    @Test
    fun `description cache key carries canonical identity`() {
        val series = StreamItem(
            id = "1", name = "Harry Potter",
            type = ContentType.SERIES,
            canonicalId = "tmdb:tv:224377",
        )
        val movie = series.copy(canonicalId = "tmdb:movie:671")
        assertTrue(
            EpisodeTitles.cacheKey(series, false) !=
                EpisodeTitles.cacheKey(movie, false)
        )
        assertTrue(
            EpisodeTitles.cacheKey(series, true) !=
                EpisodeTitles.cacheKey(series, false)
        )
    }

    @Test
    fun `search meta id rejects wrong type and remakes`() {
        val mixed = Json.parseToJsonElement(
            """
            {"metas":[
              {"id":"tmdb:671","name":"Harry Potter",
               "type":"movie","releaseInfo":"2001"},
              {"id":"tmdb:224377","name":"Harry Potter",
               "type":"series","releaseInfo":"2027"}
            ]}
            """.trimIndent(),
        ) as JsonObject
        assertEquals(
            "tmdb:224377",
            EpisodeTitles.matchSearchMetaId(
                mixed, "Harry Potter", null, "series",
            ),
        )
        val remakes = Json.parseToJsonElement(
            """
            {"metas":[
              {"id":"tmdb:841","name":"Dune","type":"movie",
               "releaseInfo":"1984"},
              {"id":"tmdb:438631","name":"Dune","type":"movie",
               "releaseInfo":"2021"}
            ]}
            """.trimIndent(),
        ) as JsonObject
        assertNull(
            EpisodeTitles.matchSearchMetaId(
                remakes, "Dune", null, "movie",
            )
        )
    }
}

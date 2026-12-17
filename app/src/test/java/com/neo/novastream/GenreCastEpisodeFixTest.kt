package com.neo.novastream

import com.neo.novastream.data.CastMember
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.EpisodeTitles
import com.neo.novastream.data.ImdbRatings
import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.TmdbCast
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.2.132: Mandalorian genre pile-up + one-person cast + SxxExx titles. */
class GenreCastEpisodeFixTest {

    @Test
    fun `amp entity never becomes a genre`() {
        assertEquals(
            listOf("Sci-Fi", "Fantasy"),
            CatalogQuery.splitGenres("Sci-Fi &amp; Fantasy"),
        )
        assertEquals(
            listOf("Action", "Adventure"),
            CatalogQuery.splitGenres("Action &#38; Adventure"),
        )
    }

    @Test
    fun `combined genres expand dedupe and cap at four`() {
        // Server + Cinemeta + TMDB as seen for The Mandalorian.
        val merged = ImdbRatings.mergeGenres(
            "Sci-Fi &amp; Fantasy / Drama",
            listOf(
                "Action", "Adventure", "Fantasy",
                "Sci-Fi & Fantasy", "Action & Adventure",
            ),
        )
        assertEquals("Sci-Fi / Fantasy / Drama / Action", merged)
        assertEquals(
            "Drama / Romance",
            ImdbRatings.mergeGenres("Drama", listOf("Drama", "Romance")),
        )
    }

    @Test
    fun `one server actor does not hide the rest of the cast`() {
        val server = listOf(CastMember("Pedro Pascal"))
        val enriched = listOf(
            CastMember("Pedro Pascal", "Din Djarin", "https://x/p.jpg"),
            CastMember("Katee Sackhoff", "Bo-Katan Kryze", "https://x/k.jpg"),
            CastMember("Carl Weathers", "Greef Carga", "https://x/c.jpg"),
        )
        val merged = TmdbCast.mergeCast(server, enriched)
        assertEquals(
            listOf("Pedro Pascal", "Katee Sackhoff", "Carl Weathers"),
            merged.map { it.name },
        )
        assertEquals("Din Djarin", merged[0].character)
    }

    @Test
    fun `guestcast first episode per season and cinemeta names parse`() {
        val episodes = JsonUtil.json.parseToJsonElement(
            """[{"id":11,"season":1,"number":2},{"id":10,"season":1,"number":1},
                {"id":20,"season":2,"number":1},{"id":99,"season":0,"number":1}]""",
        ) as JsonArray
        assertEquals(listOf(10, 20), TmdbCast.firstEpisodeIdsPerSeason(episodes))
        val cinemeta = JsonUtil.json.parseToJsonElement(
            """{"meta":{"cast":["Pedro Pascal","Chris Bartlett","Katee Sackhoff"]}}""",
        ) as JsonObject
        assertEquals(3, TmdbCast.parseCinemetaCast(cinemeta).size)
    }

    @Test
    fun `embedded sxxexx filename titles need and strip to real name`() {
        assertTrue(EpisodeTitles.needsTitle("The Mandalorian S01E01 Chapter 1"))
        assertTrue(EpisodeTitles.needsTitle("Show.Name.S02E03.Episode.Name.1080p.WEB-DL"))
        assertTrue(EpisodeTitles.needsTitle("Chapter 1 1080p"))
        assertFalse(EpisodeTitles.needsTitle("Chapter 1: The Mandalorian"))
        assertFalse(EpisodeTitles.needsTitle("A Proper Introduction"))
        assertEquals(
            "Chapter 1 The Mandalorian",
            EpisodeTitles.displayTitle("The Mandalorian S01E01 Chapter 1 The Mandalorian"),
        )
        assertEquals(
            "A Shadow of the Past",
            EpisodeTitles.displayTitle(
                "The.Lord.of.the.Rings.S01E01.A.Shadow.of.the.Past.1080p.WEB-DL.x264.mkv",
            ),
        )
        assertEquals(
            "Chapter 1",
            EpisodeTitles.displayTitle("Chapter 1 S01E01"),
        )
        assertEquals("Adar", EpisodeTitles.displayTitle("Adar"))
    }

    @Test
    fun `episode stills parse from tvmaze and cinemeta`() {
        val tvmaze = JsonUtil.json.parseToJsonElement(
            """[{"season":1,"number":1,"name":"Chapter 1",
                 "image":{"medium":"https://static.tvmaze.com/m.jpg",
                          "original":"https://static.tvmaze.com/o.jpg"}},
                {"season":1,"number":2,"name":"Chapter 2","image":null}]""",
        ) as JsonArray
        val meta = EpisodeTitles.parseTvmazeEpisodeMeta(tvmaze)
        assertEquals("https://static.tvmaze.com/m.jpg", meta[1 to 1]?.still)
        assertEquals("", meta[1 to 2]?.still)
        val cinemeta = JsonUtil.json.parseToJsonElement(
            """{"meta":{"videos":[
                {"season":1,"episode":1,"name":"Chapter 1",
                 "thumbnail":"https://episodes.metahub.space/x/w780.jpg"},
                {"season":0,"episode":1,"name":"Special",
                 "thumbnail":"https://episodes.metahub.space/s.jpg"}]}}""",
        ) as JsonObject
        val videos = EpisodeTitles.parseMetaVideoMeta(cinemeta)
        assertEquals(
            "https://episodes.metahub.space/x/w780.jpg", videos[1 to 1]?.still,
        )
        assertEquals(1, videos.size)
    }
}

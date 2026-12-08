package com.neo.novastream

import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.SortMode
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TrailerCandidate
import com.neo.novastream.data.TrailerSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.2.4: official-trailer ranking + Movies/Series default sort. */
class TrailerSortTest {

    @Test
    fun `official trailer beats scene interview teaser and fan made`() {
        val candidates = listOf(
            TrailerCandidate("aaaaaaaaaaa", "Ghosted | Official Trailer | Apple TV+", "Apple TV", 145),
            TrailerCandidate("bbbbbbbbbbb", "Ghosted (2023) - Elevator Scene", "Movieclips", 90),
            TrailerCandidate("ccccccccccc", "Chris Evans Ghosted Interview", "ET", 300),
            TrailerCandidate("ddddddddddd", "GHOSTED Official Teaser (2023)", "Rapid Trailer", 45),
            TrailerCandidate("eeeeeeeeeee", "Ghosted Official Trailer Fan Made", "Fan Channel", 120),
            TrailerCandidate("fffffffffff", "Ghosted Trailer Review", "Reviewer", 600),
            TrailerCandidate("ggggggggggg", "GHOSTED Official Trailer (2023)", "Rapid Trailer", 140),
            TrailerCandidate("hhhhhhhhhhh", "Some Other Movie Official Trailer", "Netflix", 120),
        )
        val ranked = TrailerSearch.rankTrailers(candidates, "Ghosted", 2023)
        val ids = ranked.map { it.videoId }
        // Studio official trailer first; teaser kept but below real trailers;
        // scene/interview/fan-made/review/other-movie rejected outright.
        assertEquals("aaaaaaaaaaa", ids.first())
        assertTrue(ids.contains("ggggggggggg"))
        assertTrue(ids.indexOf("ddddddddddd") > ids.indexOf("ggggggggggg"))
        assertTrue(ids.none { it in setOf("bbbbbbbbbbb", "ccccccccccc", "eeeeeeeeeee", "fffffffffff", "hhhhhhhhhhh") })
    }

    @Test
    fun `server trailer id ranked but official search result preferred`() {
        val candidates = listOf(
            TrailerCandidate("aaaaaaaaaaa", "The Avengers Official Trailer", "Marvel Entertainment", 130),
            TrailerCandidate("bbbbbbbbbbb", "", "", 0, fromServer = true),
        )
        val ranked = TrailerSearch.rankTrailers(candidates, "The Avengers", 2012)
        assertEquals("aaaaaaaaaaa", ranked.first().videoId)
        // Alone, the server id is still usable.
        val only = TrailerSearch.rankTrailers(
            listOf(candidates[1]), "The Avengers", 2012,
        )
        assertEquals(listOf("bbbbbbbbbbb"), only.map { it.videoId })
    }

    @Test
    fun `extract video id from urls and raw id`() {
        assertEquals("5jGtUj8lE1U", TrailerSearch.extractVideoId("5jGtUj8lE1U"))
        assertEquals(
            "5jGtUj8lE1U",
            TrailerSearch.extractVideoId("https://www.youtube.com/watch?v=5jGtUj8lE1U&t=3"),
        )
        assertEquals(
            "5jGtUj8lE1U",
            TrailerSearch.extractVideoId("https://youtu.be/5jGtUj8lE1U"),
        )
        assertEquals("", TrailerSearch.extractVideoId("not a trailer"))
    }

    @Test
    fun `invidious fixture parses candidates`() {
        // Trimmed REAL invidious.materialio.us search response shape.
        val body = """[{"type":"video","title":"GHOSTED Official Trailer (2023)",
          "videoId":"5jGtUj8lE1U","author":"Rapid Trailer","lengthSeconds":141},
          {"type":"channel","title":"Apple TV","authorId":"UC123"}]"""
        val parsed = TrailerSearch.parseInvidious(body)
        assertEquals(1, parsed.size)
        assertEquals("5jGtUj8lE1U", parsed[0].videoId)
        assertEquals("Rapid Trailer", parsed[0].channel)
        assertEquals(141L, parsed[0].durationSecs)
    }

    @Test
    fun `movies and series default to recently added live stays name`() {
        assertEquals(SortMode.RECENT, CatalogQuery.defaultSortFor(ContentType.VOD))
        assertEquals(SortMode.RECENT, CatalogQuery.defaultSortFor(ContentType.SERIES))
        assertEquals(SortMode.NAME, CatalogQuery.defaultSortFor(ContentType.LIVE))
    }

    @Test
    fun `recent sort uses added then year then id`() {
        fun item(id: String, name: String, added: Long, year: String) = StreamItem(
            id = id, name = name, type = ContentType.VOD,
            added = added, releaseDate = year,
        )
        val items = listOf(
            item("1", "Old Added", added = 100, year = "2024"),
            item("2", "New Added", added = 200, year = "2020"),
            item("3", "No Added Newer Year", added = 0, year = "2025"),
            item("4", "No Added Older Year", added = 0, year = "2023"),
            item("9", "No Added Same Year Higher Id", added = 0, year = "2025"),
        )
        val sorted = CatalogQuery.filterAndSort(
            items, null, "", SortMode.RECENT, hideAdult = false,
        )
        assertEquals(listOf("2", "1", "9", "3", "4"), sorted.map { it.id })
    }
}

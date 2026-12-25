package com.neo.novastream

import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.JsonUtil.obj
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.XtreamApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.2.133: "Stranger Things 4K" showed Season 1 · 0 episodes.
 * Covers every get_series_info episode shape panels return and
 * the quality-duplicate twin matching behind the fallback.
 */
class SeriesEpisodesFallbackTest {

    private val api = XtreamApi("TestUA")
    private val item = StreamItem(
        id = "900", name = "Stranger Things 4K",
        type = ContentType.SERIES,
    )

    private fun parse(json: String) =
        api.parseSeriesDetail(JsonUtil.parseOrNull(json).obj()!!, item)

    @Test
    fun `classic season to array shape still parses`() {
        val detail = parse(
            """{"info":{"name":"Stranger Things"},"seasons":[{"season_number":1}],
               "episodes":{"1":[
                 {"id":"11","title":"Chapter One","episode_num":1,"season":1,
                  "container_extension":"mkv","info":{"plot":"p","duration_secs":3000}},
                 {"id":"12","title":"Chapter Two","episode_num":2,"season":1}]}}""",
        )
        assertEquals(listOf(1), detail.seasons)
        assertEquals(2, detail.episodes.size)
        assertEquals("Chapter One", detail.episodes[0].title)
        assertEquals("mkv", detail.episodes[0].ext)
    }

    @Test
    fun `season to id-keyed episode object parses`() {
        val detail = parse(
            """{"seasons":[{"season_number":1},{"season_number":2}],
               "episodes":{"1":{"101":{"id":"101","title":"One","episode_num":1},
                                "102":{"id":"102","title":"Two","episode_num":2}},
                           "2":{"201":{"id":"201","title":"Three","episode_num":1}}}}""",
        )
        assertEquals(listOf(1, 2), detail.seasons)
        assertEquals(3, detail.episodes.size)
        assertEquals(2, detail.episodes[2].season)
    }

    @Test
    fun `flat id-keyed episodes use their own season fields`() {
        val detail = parse(
            """{"episodes":{"555":{"episode_id":"555","name":"Pilot",
                                   "episode_number":1,"season_number":1},
                            "556":{"stream_id":556,"title":"Stranger Things S01E02",
                                   "container_extension":"mkv"}}}""",
        )
        assertEquals(2, detail.episodes.size)
        assertEquals("Pilot", detail.episodes[0].title)
        assertEquals(1, detail.episodes[1].season)
        assertEquals(2, detail.episodes[1].episodeNum)
    }

    @Test
    fun `flat episode list and season groups parse`() {
        val flat = parse(
            """{"episodes":[{"id":"1","title":"A","episode_num":1,"season":3},
                            {"id":"2","title":"B","episode_num":2,"season":3}]}""",
        )
        assertEquals(listOf(3), flat.seasons)
        assertEquals(2, flat.episodes.size)

        val grouped = parse(
            """{"episodes":[{"season_number":1,"episodes":[
                              {"id":"1","title":"A","episode_num":1}]},
                            {"season_number":2,"episodes":[
                              {"id":"2","title":"B","episode_num":1}]}]}""",
        )
        assertEquals(listOf(1, 2), grouped.seasons)
        assertEquals(2, grouped.episodes.size)
    }

    @Test
    fun `episodes nested under info parse and metadata invents no empty seasons`() {
        val detail = parse(
            """{"info":{"episodes":{"4":[{"id":"9","title":"Late","episode_num":1}]}},
               "seasons":[{"season_number":1},{"season_number":2},
                          {"season_number":3},{"season_number":4}]}""",
        )
        assertEquals(listOf(4), detail.seasons)
        assertEquals(1, detail.episodes.size)
    }

    @Test
    fun `no episodes keeps panel season metadata only`() {
        val detail = parse(
            """{"info":{"name":"Stranger Things"},
               "seasons":[{"season_number":1}],"episodes":[]}""",
        )
        assertTrue(detail.episodes.isEmpty())
        assertEquals(listOf(1), detail.seasons)
    }

    private fun series(
        id: String, name: String, year: String = "",
        categoryId: String = "", genre: String = "", cast: String = "",
        canonicalId: String = "",
    ) = StreamItem(
        id = id, name = name, type = ContentType.SERIES,
        categoryId = categoryId, genre = genre, cast = cast,
        releaseDate = year, canonicalId = canonicalId,
    )

    @Test
    fun `4K copy falls back to lighter twin even with latest-season year`() {
        val opened = series("1", "Stranger Things 4K", "2025-11-26")
        val pool = listOf(
            opened,
            series("2", "Stranger Things", "2016-07-15"),
            series("3", "Stranger Things FHD", "2016-07-15"),
            series("4", "Stranger Things: Tales from 85", "2026-01-01"),
            series("5", "Dark 4K", "2020-01-01"),
        )
        val candidates =
            CatalogQuery.seriesEpisodeFallbackCandidates(opened, pool)
        assertEquals(listOf("3", "2"), candidates.map { it.id })
    }

    @Test
    fun `untagged remakes from different years are not twins`() {
        val opened = series("1", "Charmed", "2018-10-14")
        val pool = listOf(
            opened,
            series("2", "Charmed", "1998-10-07"),
            series("3", "Charmed", "2018-10-14"),
        )
        val candidates =
            CatalogQuery.seriesEpisodeFallbackCandidates(opened, pool)
        assertEquals(listOf("3"), candidates.map { it.id })
    }

    @Test
    fun `different canonical ids never borrow episodes`() {
        val opened = series(
            "1", "Harry Potter", canonicalId = "tmdb:tv:224377",
        )
        val pool = listOf(
            opened,
            series(
                "2", "Harry Potter",
                canonicalId = "tmdb:tv:999999",
            ),
            series("3", "Harry Potter"),
        )
        assertEquals(
            listOf("3"),
            CatalogQuery.seriesEpisodeFallbackCandidates(
                opened, pool,
            ).map { it.id },
        )
    }

    @Test
    fun `shared cast evidence qualifies a year-mismatched twin`() {
        val opened = series(
            "1", "Some Show", "2024-01-01", cast = "Millie Bobby Brown",
        )
        val pool = listOf(
            opened,
            series("2", "Some Show", "2019-01-01", cast = "Millie Bobby Brown"),
        )
        assertEquals(
            listOf("2"),
            CatalogQuery.seriesEpisodeFallbackCandidates(opened, pool)
                .map { it.id },
        )
    }
}

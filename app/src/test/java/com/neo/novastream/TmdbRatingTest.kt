package com.neo.novastream

import com.neo.novastream.data.ContentType
import com.neo.novastream.data.ImdbRatings
import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TmdbRatings
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v1.2.23: TMDB rating replaces the useless server rating. */
class TmdbRatingTest {

    private val search = JsonUtil.json.parseToJsonElement(
        """
        {"metas":[
          {"name":"Extraction","releaseInfo":"2020","imdbRating":"6.8","id":"tmdb:545609"},
          {"name":"Extraction","releaseInfo":"2015","imdbRating":"5.1","id":"tmdb:1"},
          {"name":"Other","releaseInfo":"2020","imdbRating":"9.9","id":"tmdb:2"}
        ]}
        """.trimIndent()
    ) as JsonObject

    @Test
    fun `matches exact title and year`() {
        assertEquals(6.8, TmdbRatings.matchTmdbRating(search, "Extraction 4K", 2020)!!, 0.001)
        assertEquals(5.1, TmdbRatings.matchTmdbRating(search, "Extraction", 2015)!!, 0.001)
    }

    // Fight for My Way 2026 (tmdb:340229) is 10.0 from exactly 1
    // TMDB vote and has no IMDb rating; the addon exposes no
    // vote_count, so > 9.5 hides as low-vote noise. Exactly 9.5
    // is real (Breaking Bad) and must show (v1.2.119).
    @Test
    fun `low vote 10 is hidden not shown`() {
        val fight = JsonUtil.json.parseToJsonElement(
            """
            {"metas":[
              {"name":"Fight for My Way","releaseInfo":"2017-2017","imdbRating":"8.0","id":"tmdb:70813"},
              {"name":"Fight for My Way","releaseInfo":"2026-","imdbRating":"10.0","id":"tmdb:340229"}
            ]}
            """.trimIndent()
        ) as JsonObject
        assertNull(TmdbRatings.matchTmdbRating(fight, "Fight for My Way 2026", 2026))
        assertEquals(8.0, TmdbRatings.matchTmdbRating(fight, "Fight for My Way", 2017)!!, 0.001)
        // Already-cached fake values hide at read time too, and do
        // not poison sort/filter via effectiveRating.
        val item = StreamItem(
            id = "1", name = "Fight for My Way 2026",
            type = ContentType.SERIES, releaseDate = "2026",
        )
        val tmdbCache = mapOf(TmdbRatings.cacheKey(item) to "10.0")
        assertNull(TmdbRatings.ratingFromCache(item, tmdbCache))
        assertEquals(0.0, ImdbRatings.effectiveRating(item, emptyMap(), tmdbCache), 0.001)
        val imdbCache = mapOf(ImdbRatings.cacheKey(item) to "10.0|tt50223997")
        assertEquals(0.0, ImdbRatings.effectiveRating(item, imdbCache), 0.001)
        // Believable top-end averages still show, incl. exactly 9.5.
        assertEquals(true, TmdbRatings.plausible(9.3))
        assertEquals(true, TmdbRatings.plausible(9.5))
        assertEquals(false, TmdbRatings.plausible(9.6))
        assertEquals(false, TmdbRatings.plausible(10.0))
    }

    // v1.2.119: Breaking Bad is IMDb 9.5 (tt0903747, verified
    // live on Cinemeta + TMDB addon, both return 9.5); the old
    // >= 9.5 guard hid its chip in Top Rated.
    @Test
    fun `breaking bad 9_5 shows`() {
        val bb = JsonUtil.json.parseToJsonElement(
            """
            {"metas":[
              {"name":"Breaking Bad","releaseInfo":"2008-2013","imdbRating":"9.5","id":"tmdb:1396","imdb_id":"tt0903747"}
            ]}
            """.trimIndent()
        ) as JsonObject
        assertEquals(9.5, TmdbRatings.matchTmdbRating(bb, "Breaking Bad", 2008)!!, 0.001)
        assertEquals(9.5, TmdbRatings.matchTmdbRating(bb, "Breaking Bad 4K", null)!!, 0.001)
        val item = StreamItem(
            id = "2", name = "Breaking Bad",
            type = ContentType.SERIES, releaseDate = "2008",
        )
        val imdbCache = mapOf(ImdbRatings.cacheKey(item) to "9.5|tt0903747")
        assertEquals(9.5, ImdbRatings.effectiveRating(item, imdbCache), 0.001)
        assertEquals(
            "tt0903747",
            ImdbRatings.matchCinemeta(bb, "Breaking Bad", 2008),
        )
    }

    // Wrong server year (latest season / re-release) must not hide
    // a unique exact-title match; remakes still require the year.
    @Test
    fun `unique exact title survives wrong server year`() {
        val bb = JsonUtil.json.parseToJsonElement(
            """
            {"metas":[
              {"name":"Breaking Bad","releaseInfo":"2008","imdbRating":"9.5","id":"tt0903747","imdb_id":"tt0903747"}
            ]}
            """.trimIndent()
        ) as JsonObject
        assertEquals("tt0903747", ImdbRatings.matchCinemeta(bb, "Breaking Bad", 2013))
        assertEquals(9.5, TmdbRatings.matchTmdbRating(bb, "Breaking Bad", 2013)!!, 0.001)
        // Two exact titles + wrong year: still no guess.
        assertNull(TmdbRatings.matchTmdbRating(search, "Extraction", 1999))
    }

    // Bad Day 2026 (tmdb:1515392, verified live 2026-12-17):
    // TMDB 6.1 + genre Comedy, server genre blank, Cinemeta has
    // Action/Comedy but no IMDb rating yet — Featured showed the
    // TMDB chip with NO genre because genres were discarded.
    @Test
    fun `bad day tmdb genre survives rating fallback`() {
        val badDay = JsonUtil.json.parseToJsonElement(
            """
            {"metas":[
              {"name":"Bad Day","releaseInfo":"2026","imdbRating":"6.1",
               "id":"tmdb:1515392","imdb_id":"tt37593192",
               "genre":["Comedy"],"genres":["Comedy"]},
              {"name":"Bad Day","releaseInfo":"2008","imdbRating":"4.1",
               "id":"tmdb:38403","genre":["Crime","Thriller"]}
            ]}
            """.trimIndent()
        ) as JsonObject
        val matched = TmdbRatings.matchTmdb(badDay, "Bad Day 2026", 2026)!!
        assertEquals(6.1, matched.first, 0.001)
        assertEquals(listOf("Comedy"), matched.second)
        // Cache round-trip: rating + genres; old rating-only entry
        // still parses its rating and reports no genres (backfill).
        val item = StreamItem(
            id = "3", name = "Bad Day 2026",
            type = ContentType.VOD, releaseDate = "2026",
        )
        val cache = mapOf(
            TmdbRatings.cacheKey(item) to
                TmdbRatings.encodeCache(matched.first, matched.second),
        )
        assertEquals(6.1, TmdbRatings.ratingFromCache(item, cache)!!, 0.001)
        assertEquals(
            listOf("Comedy"),
            TmdbRatings.genresFromCacheValue(cache.values.first()),
        )
        assertEquals(
            emptyList<String>(), TmdbRatings.genresFromCacheValue("6.1"),
        )
        // Merged display genre: blank server genre + TMDB fallback.
        assertEquals(
            "Comedy",
            ImdbRatings.mergeGenres("", listOf("Comedy")),
        )
        assertEquals(
            "Action / Comedy",
            ImdbRatings.mergeGenres("", listOf("Action", "Comedy", "Comedy")),
        )
    }

    @Test
    fun `no match for wrong year or title`() {
        assertNull(TmdbRatings.matchTmdbRating(search, "Extraction", 1999))
        assertNull(TmdbRatings.matchTmdbRating(search, "Missing", 2020))
    }
}

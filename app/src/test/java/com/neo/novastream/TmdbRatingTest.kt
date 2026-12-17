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

    // v1.2.118: Fight for My Way 2026 (tmdb:340229) is 10.0 from
    // exactly 1 TMDB vote and has no IMDb rating; the addon exposes
    // no vote_count, so >= 9.5 must hide as low-vote noise.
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
        // Believable top-end averages still show.
        assertEquals(true, TmdbRatings.plausible(9.3))
        assertEquals(false, TmdbRatings.plausible(9.5))
    }

    @Test
    fun `no match for wrong year or title`() {
        assertNull(TmdbRatings.matchTmdbRating(search, "Extraction", 1999))
        assertNull(TmdbRatings.matchTmdbRating(search, "Missing", 2020))
    }
}

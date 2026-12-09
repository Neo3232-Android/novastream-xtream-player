package com.neo.novastream

import com.neo.novastream.data.JsonUtil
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

    @Test
    fun `no match for wrong year or title`() {
        assertNull(TmdbRatings.matchTmdbRating(search, "Extraction", 1999))
        assertNull(TmdbRatings.matchTmdbRating(search, "Missing", 2020))
    }
}

package com.neo.novastream

import com.neo.novastream.data.BackdropArt
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.ImdbRatings
import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TmdbRatings
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RatingAmbiguityTest {
    private fun json(text: String): JsonObject =
        JsonUtil.json.parseToJsonElement(text) as JsonObject

    private val ritual = json(
        """{"metas":[
          {"name":"Ritual","type":"movie","releaseInfo":"2000",
           "imdbRating":"7.5","id":"tmdb:1","imdb_id":"tt0269856",
           "director":["Hideaki Anno"],"genre":["Drama"]},
          {"name":"Ritual","type":"movie","releaseInfo":"2000",
           "imdbRating":"5.9","id":"tmdb:2","imdb_id":"tt0210952",
           "director":["Other Director"],"genre":["Horror"]}
        ]}""",
    )
    private val ray = json(
        """{"metas":[
          {"name":"Ray","type":"movie","releaseInfo":"2004",
           "imdbRating":"7.7","id":"tmdb:1677","imdb_id":"tt0350258",
           "cast":["Jamie Foxx"],"genre":["Drama"]},
          {"name":"Ray","type":"movie","releaseInfo":"2004",
           "imdbRating":"0.0","id":"tmdb:1211840","genre":["Drama"]}
        ]}""",
    )
    private val delirium = json(
        """{"metas":[
          {"name":"Delirium","type":"movie","releaseInfo":"2018",
           "imdbRating":"5.7","id":"tmdb:3","imdb_id":"tt2069797",
           "director":["Dennis Iliadis"],"genre":["Horror"]},
          {"name":"Delirium","type":"movie","releaseInfo":"2018",
           "imdbRating":"3.4","id":"tmdb:4","imdb_id":"tt3131050",
           "director":["Johnny Martin"],"genre":["Horror"]}
        ]}""",
    )

    @Test
    fun `ambiguous is not absent and never guesses`() {
        assertEquals(
            BackdropArt.MatchResult.Ambiguous,
            ImdbRatings.matchCinemetaResult(ritual, "Ritual", 2000),
        )
        assertEquals(
            BackdropArt.MatchResult.Ambiguous,
            TmdbRatings.matchTmdbResult(delirium, "Delirium", 2018),
        )
        assertEquals(
            BackdropArt.MatchResult.Absent,
            ImdbRatings.matchCinemetaResult(
                json("""{"metas":[]}"""), "Ritual", 2000,
            ),
        )
    }

    @Test
    fun `director and cast disambiguate exact screenshot titles`() {
        assertEquals(
            "tt0269856",
            ImdbRatings.matchCinemeta(
                ritual, "Ritual", 2000,
                BackdropArt.ItemSignals(
                    directors = listOf("Hideaki Anno"),
                ),
            ),
        )
        assertEquals(
            "tt2069797",
            ImdbRatings.matchCinemeta(
                delirium, "Delirium", 2018,
                BackdropArt.ItemSignals(
                    directors = listOf("Dennis Iliadis"),
                ),
            ),
        )
        assertEquals(
            7.7,
            TmdbRatings.matchTmdb(
                ray, "Ray", 2004,
                BackdropArt.ItemSignals(cast = listOf("Jamie Foxx")),
            )!!.first,
            0.001,
        )
    }

    @Test
    fun `zero rating no id poison dropped when rated exists`() {
        // Even without cast signals, Ray short cannot poison.
        assertEquals(
            7.7,
            TmdbRatings.matchTmdb(ray, "Ray", 2004)!!.first,
            0.001,
        )
        assertEquals(
            "tt0350258",
            ImdbRatings.matchCinemeta(ray, "Ray", 2004),
        )
    }

    @Test
    fun `genre alone never guesses wrong rating`() {
        assertEquals(
            BackdropArt.MatchResult.Ambiguous,
            ImdbRatings.matchCinemetaResult(
                delirium, "Delirium", 2018,
                BackdropArt.ItemSignals(genres = listOf("Horror")),
            ),
        )
    }

    @Test
    fun `poisoned plain miss invalidates and ambiguous retries short`() {
        val item = StreamItem(
            id = "1", name = "Ritual", type = ContentType.VOD,
            releaseDate = "2000",
        )
        val key = ImdbRatings.cacheKey(item)
        ImdbRatings.resolved.remove(key)
        TmdbRatings.resolved.remove(key)
        val oldDay = System.currentTimeMillis() / 86_400_000L - 2
        ImdbRatings.loadCached(mapOf(key to "!$oldDay"))
        TmdbRatings.loadCached(mapOf(key to "!$oldDay"))
        assertTrue(ImdbRatings.needsResolve(item))
        assertTrue(TmdbRatings.needsResolve(item))
        // Same-day ambiguous stamp blocks background retry,
        // but reloading (app update) expires it immediately.
        ImdbRatings.recordAmbiguous(item)
        TmdbRatings.recordAmbiguous(item)
        assertFalse(ImdbRatings.needsResolve(item))
        assertFalse(TmdbRatings.needsResolve(item))
        val stampedImdb = ImdbRatings.resolved[key]!!
        val stampedTmdb = TmdbRatings.resolved[key]!!
        ImdbRatings.resolved.remove(key)
        TmdbRatings.resolved.remove(key)
        ImdbRatings.loadCached(mapOf(key to stampedImdb))
        TmdbRatings.loadCached(mapOf(key to stampedTmdb))
        assertTrue(ImdbRatings.needsResolve(item))
        assertTrue(TmdbRatings.needsResolve(item))
        assertTrue(
            ImdbRatings.resolved[key]!!.startsWith("?"),
        )
        ImdbRatings.resolved.remove(key)
        TmdbRatings.resolved.remove(key)
    }
}

class RatingPosterSignalTest {
    @Test fun `exact poster disambiguates ritual and delirium`() {
        val ritualSignals = BackdropArt.ItemSignals(
            posters = listOf(
                "https://image.tmdb.org/t/p/w500/h88yVKhgPAaPNEllDqsuhpQOJeL.jpg",
            ),
            genres = listOf("Drama"),
        )
        // Fixture metas need poster fields like live TMDB search.
        val root = JsonUtil.json.parseToJsonElement(
            """{"metas":[
              {"name":"Ritual","type":"movie","releaseInfo":"2000",
               "imdbRating":"7.5","id":"tmdb:39056",
               "imdb_id":"tt0269856","genre":["Drama"],
               "poster":"https://image.tmdb.org/t/p/w500/h88yVKhgPAaPNEllDqsuhpQOJeL.jpg"},
              {"name":"Ritual","type":"movie","releaseInfo":"2000",
               "imdbRating":"5.9","id":"tmdb:378181",
               "imdb_id":"tt0210952","genre":["Drama"],
               "poster":"https://image.tmdb.org/t/p/w500/vahbRvxqpTspqvFgWPoS9ThfODd.jpg"}
            ]}""",
        ) as JsonObject
        assertEquals(
            7.5,
            TmdbRatings.matchTmdb(
                root, "Ritual", 2000, ritualSignals,
            )!!.first,
            0.001,
        )
    }
}

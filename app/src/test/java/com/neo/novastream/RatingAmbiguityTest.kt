package com.neo.novastream

import com.neo.novastream.data.BackdropArt
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.ImdbRatings
import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TmdbRatings
import com.neo.novastream.data.XtreamApi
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
        // Anti-herd: load no longer expires every stamp;
        // absent misses keep their 7-day TTL.
        assertFalse(ImdbRatings.needsResolve(item))
        assertFalse(TmdbRatings.needsResolve(item))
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
        // Visible ? badge forces retry; background does not.
        assertFalse(ImdbRatings.needsResolve(item))
        assertFalse(TmdbRatings.needsResolve(item))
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

class RatingProviderDetailTest {
    private fun json(text: String): JsonObject =
        JsonUtil.json.parseToJsonElement(text) as JsonObject

    @Test fun `lean catalog plus provider detail resolves exact three`() {
        // Provider-shaped detail signals: director/cast/
        // runtime/plot, poster on provider CDN (filename
        // mismatch), exactly the device failure shape.
        val ritualSignals = BackdropArt.itemSignals(
            StreamItem(
                id = "r", name = "Ritual",
                type = ContentType.VOD, releaseDate = "2000",
                director = "Hideaki Anno",
                cast = "Shunji Iwai, Ayako Fujitani",
                genre = "Drama", durationSecs = 128 * 60L,
                plot = "filmmaker young woman ritual birthday camera",
                icon = "https://provider.example/posters/ritual.jpg",
            ),
        )
        val ritual = json(
            """{"metas":[
              {"name":"Ritual","releaseInfo":"2000","imdbRating":"7.5",
               "id":"tmdb:39056","imdb_id":"tt0269856",
               "director":["Hideaki Anno"],"genre":["Drama"],
               "runtime":"2h8min",
               "poster":"https://image.tmdb.org/t/p/w500/h88yVKhgPAaPNEllDqsuhpQOJeL.jpg",
               "description":"A disillusioned filmmaker has an encounter with a young woman who has a ritual of repeating birthday everyday camera"},
              {"name":"Ritual","releaseInfo":"2000","imdbRating":"5.9",
               "id":"tmdb:378181","imdb_id":"tt0210952",
               "director":["Stanley Bennett Clay"],"genre":["Drama"],
               "runtime":"1h19min",
               "poster":"https://image.tmdb.org/t/p/w500/vahbRvxqpTspqvFgWPoS9ThfODd.jpg",
               "description":"young man drops college family"}
            ]}""",
        )
        assertEquals(
            7.5,
            TmdbRatings.matchTmdb(
                ritual, "Ritual", 2000, ritualSignals,
            )!!.first, 0.001,
        )
        val raySignals = BackdropArt.itemSignals(
            StreamItem(
                id = "ray", name = "Ray",
                type = ContentType.VOD, releaseDate = "2004",
                director = "Taylor Hackford",
                cast = "Jamie Foxx, Kerry Washington",
                genre = "Drama, Music", durationSecs = 152 * 60L,
                plot = "Ray Charles blind piano gospel country fame",
                icon = "https://provider.example/posters/ray.jpg",
            ),
        )
        val ray = json(
            """{"metas":[
              {"name":"Ray","releaseInfo":"2004","imdbRating":"7.7",
               "id":"tmdb:1677","imdb_id":"tt0350258",
               "director":["Taylor Hackford"],"genre":["Drama","Music"],
               "runtime":"2h32min",
               "description":"Ray Charles went blind piano gospel country fame"},
              {"name":"Ray","releaseInfo":"2004","imdbRating":"0.0",
               "id":"tmdb:1211840","director":["Tony Mahony"],
               "genre":["Comedy"],"runtime":"10min",
               "description":"little kid stranded country town"}
            ]}""",
        )
        assertEquals(
            7.7,
            TmdbRatings.matchTmdb(
                ray, "Ray", 2004, raySignals,
            )!!.first, 0.001,
        )
        val deliriumSignals = BackdropArt.itemSignals(
            StreamItem(
                id = "d", name = "Delirium",
                type = ContentType.VOD, releaseDate = "2018",
                director = "Dennis Iliadis",
                cast = "Topher Grace, Genesis Rodriguez",
                genre = "Horror, Thriller",
                durationSecs = 96 * 60L,
                plot = "released mental institute inherits mansion haunted",
                icon = "https://provider.example/posters/delirium.jpg",
            ),
        )
        val delirium = json(
            """{"metas":[
              {"name":"Delirium","releaseInfo":"2018","imdbRating":"5.7",
               "id":"tmdb:340601","imdb_id":"tt2069797",
               "director":["Dennis Iliadis"],
               "genre":["Horror","Thriller"],"runtime":"1h36min",
               "description":"released mental institute inherits mansion haunted"},
              {"name":"Delirium","releaseInfo":"2018","imdbRating":"3.4",
               "id":"tmdb:401732","imdb_id":"tt3131050",
               "director":["Johnny Martin"],
               "genre":["Thriller","Horror"],"runtime":"1h26min",
               "description":"young men dare classmate porch legendary house"}
            ]}""",
        )
        assertEquals(
            5.7,
            TmdbRatings.matchTmdb(
                delirium, "Delirium", 2018, deliriumSignals,
            )!!.first, 0.001,
        )
    }

    @Test fun `zero definitive and same day ambiguous purge and overwrite`() {
        val item = StreamItem(
            id = "ray", name = "Ray",
            type = ContentType.VOD, releaseDate = "2004",
        )
        val key = ImdbRatings.cacheKey(item)
        val today = System.currentTimeMillis() / 86_400_000L
        ImdbRatings.resolved[key] = "?$today"
        TmdbRatings.resolved[key] = "0.0|Drama|$today"
        ImdbRatings.loadCached(
            mapOf(key to "!$today|tt0350258|Drama"),
        )
        TmdbRatings.loadCached(
            mapOf(key to "0.0|Drama|$today"),
        )
        assertFalse(ImdbRatings.needsResolve(item))
        assertTrue(TmdbRatings.needsResolve(item))
        assertEquals("tt0350258", ImdbRatings.imdbIdFor(item))
        // Forced fetch result overwrites ambiguous stamp.
        ImdbRatings.resolved[key] = "?$today"
        TmdbRatings.resolved[key] = "?$today"
        ImdbRatings.recordDefinitive(
            item, 7.7, "tt0350258", listOf("Drama"),
        )
        TmdbRatings.recordDefinitive(
            item, 7.7, listOf("Drama"),
        )
        assertEquals(7.7, ImdbRatings.ratingFor(item)!!, 0.001)
        assertEquals(7.7, TmdbRatings.ratingFor(item)!!, 0.001)
        ImdbRatings.resolved.remove(key)
        TmdbRatings.resolved.remove(key)
    }

    @Test
    fun `poster hash winner needs near identity and margin`() {
        val gray = IntArray(72) { (it * 37) % 251 }
        val hash = BackdropArt.dHash(gray)
        assertEquals(0, BackdropArt.hamming(hash, hash))
        assertEquals(1, BackdropArt.posterWinnerIndex(listOf(28, 4, 31)))
        assertEquals(null, BackdropArt.posterWinnerIndex(listOf(9, 12)))
        assertEquals(null, BackdropArt.posterWinnerIndex(listOf(18, 40)))
    }

    @Test
    fun `imdb priority retry due replaces tmdb backup`() {
        val today = 20_000L
        // Focker In-Law: IMDb miss cached before rating
        // existed, TMDB 6.9 showing as backup. Retry due
        // after 1 day, not locked for 7.
        assertTrue(
            ImdbRatings.retryDue(
                "!${today - 1}", "6.9|Comedy|$today", today,
            ),
        )
        assertFalse(
            ImdbRatings.retryDue(
                "!$today", "6.9|Comedy|$today", today,
            ),
        )
        // Matched id, no rating yet: retry after 1 day.
        assertTrue(
            ImdbRatings.retryDue(
                "!${today - 1}|tt1234567|Comedy", null, today,
            ),
        )
        // Plain absent, no TMDB proof: 7-day miss stands.
        assertFalse(
            ImdbRatings.retryDue("!${today - 3}", null, today),
        )
        assertTrue(
            ImdbRatings.retryDue("!${today - 7}", null, today),
        )
        // Stale IMDb hit refreshes after 30 days; fresh hit
        // and fresh miss cause zero badge effects.
        assertTrue(
            ImdbRatings.retryDue(
                "6.3|tt1234567|Comedy|${today - 30}",
                null,
                today,
            ),
        )
        assertFalse(
            ImdbRatings.retryDue(
                "6.3|tt1234567|Comedy|${today - 29}",
                null,
                today,
            ),
        )
        assertTrue(ImdbRatings.retryDue(null, null, today))
    }

    @Test
    fun `refresh miss never erases known imdb rating`() {
        val item = StreamItem(
            id = "focker",
            name = "Focker In-Law",
            type = ContentType.VOD,
            releaseDate = "2025",
        )
        val key = ImdbRatings.cacheKey(item)
        val oldDay = System.currentTimeMillis() / 86_400_000L - 40
        ImdbRatings.resolved[key] =
            "6.3|tt1234567|Comedy|$oldDay"
        try {
            assertTrue(ImdbRatings.needsResolve(item))
            ImdbRatings.recordMiss(item)
            assertEquals(6.3, ImdbRatings.ratingFor(item)!!, 0.001)
            assertFalse(ImdbRatings.needsResolve(item))
            ImdbRatings.recordAmbiguous(item)
            assertEquals(6.3, ImdbRatings.ratingFor(item)!!, 0.001)
            ImdbRatings.recordDefinitive(
                item, 0.0, "tt1234567", listOf("Comedy"),
            )
            assertEquals(6.3, ImdbRatings.ratingFor(item)!!, 0.001)
        } finally {
            ImdbRatings.resolved.remove(key)
        }
    }

    @Test
    fun `provider duration aliases parse`() {
        assertEquals(7680L, XtreamApi.parseDurationSecs("02:08:00"))
        assertEquals(5760L, XtreamApi.parseDurationSecs("96 min"))
        assertEquals(9120L, XtreamApi.parseDurationSecs("2h 32m"))
    }
}

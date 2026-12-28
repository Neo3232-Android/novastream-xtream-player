package com.neo.novastream

import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.Episode
import com.neo.novastream.data.SeriesDetail
import com.neo.novastream.data.StreamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Provider franchise grouping (Mohammed, Harry Potter
 * 2026-12-25): the panel grouped the films under a series
 * entry, so Season 1 listed the movies while TMDB cast/art
 * matched the real HBO series. Films must be quarantined,
 * never presented or played as episodes.
 */
class SeriesIntegrityTest {

    private fun series(name: String, id: String = "s1") = StreamItem(
        id = id, name = name, type = ContentType.SERIES,
    )

    private fun movie(name: String, id: String) = StreamItem(
        id = id, name = name, type = ContentType.VOD,
    )

    private fun episode(
        title: String,
        num: Int,
        minutes: Long,
        year: String = "",
    ) = Episode(
        id = "e$num",
        title = title,
        season = 1,
        episodeNum = num,
        durationSecs = minutes * 60,
        releaseDate = year,
    )

    private val harryFilms = listOf(
        "Harry Potter and the Philosopher's Stone 2001" to 152L,
        "Harry Potter and the Chamber of Secrets 2002" to 161L,
        "Harry Potter and the Prisoner of Azkaban 2004" to 142L,
        "Harry Potter and the Goblet of Fire 2005" to 157L,
        "Harry Potter and the Order of the Phoenix 2007" to 138L,
        "Harry Potter and the Half-Blood Prince 2009" to 153L,
        "Harry Potter and the Deathly Hallows Part 1 2010" to 146L,
        "Harry Potter and the Deathly Hallows Part 2 2011" to 130L,
    )

    @Test
    fun `harry potter films are quarantined not season one`() {
        val episodes = harryFilms.mapIndexed { index, (title, mins) ->
            episode(title, index + 1, mins)
        }
        val movies = harryFilms.mapIndexed { index, (title, _) ->
            movie(title, "m$index")
        }
        val detail = SeriesDetail(
            item = series("Harry Potter"),
            seasons = listOf(1),
            episodes = episodes,
        )
        assertTrue(
            CatalogQuery.isMovieFranchiseEpisodeList(
                detail.item, episodes, movies,
            )
        )
        val sanitized = CatalogQuery.sanitizeSeriesDetail(
            detail, movies,
        )
        assertTrue(sanitized.episodes.isEmpty())
        assertTrue(sanitized.seasons.isEmpty())
        assertEquals(
            CatalogQuery.EPISODES_BLOCKED_MOVIE_FRANCHISE,
            sanitized.episodesBlockedReason,
        )
        // Identity stays: cast/art still belong to the series.
        assertEquals("Harry Potter", sanitized.item.name)
    }

    @Test
    fun `harry potter films quarantined even without catalog`() {
        // Cached detail can paint before the catalog loads.
        val episodes = harryFilms.mapIndexed { index, (title, mins) ->
            episode(title, index + 1, mins)
        }
        assertTrue(
            CatalogQuery.isMovieFranchiseEpisodeList(
                series("Harry Potter"), episodes,
            )
        )
    }

    @Test
    fun `similar franchise collection is quarantined`() {
        val films = listOf(
            "Star Wars A New Hope 1977" to 121L,
            "Star Wars The Empire Strikes Back 1980" to 124L,
            "Star Wars Return of the Jedi 1983" to 131L,
            "Star Wars The Phantom Menace 1999" to 136L,
        )
        val episodes = films.mapIndexed { index, (title, mins) ->
            episode(title, index + 1, mins)
        }
        val movies = films.mapIndexed { index, (title, _) ->
            movie(title, "m$index")
        }
        assertTrue(
            CatalogQuery.isMovieFranchiseEpisodeList(
                series("Star Wars"), episodes, movies,
            )
        )
    }

    @Test
    fun `real harry potter episodes stay`() {
        val episodes = listOf(
            episode("The Boy Who Lived", 1, 58, "2026-12-25"),
            episode("The Vanishing Glass", 2, 55, "2026-12-25"),
            episode("The Letters from No One", 3, 57, "2027-01-03"),
            episode("The Keeper of the Keys", 4, 56, "2027-01-10"),
        )
        val movies = harryFilms.mapIndexed { index, (title, _) ->
            movie(title, "m$index")
        }
        assertFalse(
            CatalogQuery.isMovieFranchiseEpisodeList(
                series("Harry Potter"), episodes, movies,
            )
        )
    }

    @Test
    fun `long real episodes stay`() {
        // Sherlock-style 90-minute episodes are not films.
        val episodes = listOf(
            episode("A Study in Pink", 1, 88, "2010-07-25"),
            episode("The Blind Banker", 2, 89, "2010-08-01"),
            episode("The Great Game", 3, 89, "2010-08-08"),
            episode("A Scandal in Belgravia", 4, 89, "2012-01-01"),
        )
        assertFalse(
            CatalogQuery.isMovieFranchiseEpisodeList(
                series("Sherlock"), episodes, emptyList(),
            )
        )
    }

    @Test
    fun `provider art urls normalize or blank`() {
        assertEquals(
            "https://image.tmdb.org/t/p/w500/abc.jpg",
            CatalogQuery.normalizeArtUrl("/abc.jpg"),
        )
        assertEquals(
            "https://img.example/poster.jpg",
            CatalogQuery.normalizeArtUrl("//img.example/poster.jpg"),
        )
        assertEquals("", CatalogQuery.normalizeArtUrl("null"))
        assertEquals("", CatalogQuery.normalizeArtUrl("poster.jpg"))
        assertEquals(
            "https://img.example/poster.jpg",
            CatalogQuery.normalizeArtUrl(
                " https://img.example/poster.jpg ",
            ),
        )
    }

    @Test
    fun `sanitize is idempotent and empty detail untouched`() {
        // Polish v1.2.320: already-quarantined / empty details
        // return the same instance (no catalog rescan).
        val blocked = SeriesDetail(
            item = series("Harry Potter"),
            episodesBlockedReason =
                CatalogQuery.EPISODES_BLOCKED_MOVIE_FRANCHISE,
        )
        assertSame(
            blocked,
            CatalogQuery.sanitizeSeriesDetail(
                blocked, listOf(movie("Anything 2001", "m1")),
            ),
        )
        val empty = SeriesDetail(item = series("Sherlock"))
        assertSame(
            empty,
            CatalogQuery.sanitizeSeriesDetail(empty, emptyList()),
        )
    }
}

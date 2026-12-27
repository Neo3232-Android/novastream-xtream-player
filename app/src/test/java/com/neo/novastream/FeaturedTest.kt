package com.neo.novastream

import com.neo.novastream.data.Catalog
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.Featured
import com.neo.novastream.data.HomeSnapshot
import com.neo.novastream.data.StreamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeaturedTest {
    @Test fun parsesPopularAndMatchesCatalog() {
        val json = """{"metas":[{"name":"Extraction","releaseInfo":"2020"},
            {"name":"Breaking Bad","releaseInfo":"2008-2013"},
            {"name":"Obscure Not On Server","releaseInfo":"2024"}]}"""
        val popular = Featured.parseCatalog(json, isSeries = false)
        assertEquals(3, popular.size)
        assertEquals(2020, popular[0].year)
        val catalog = Catalog(
            vod = listOf(StreamItem(id = "1", name = "Extraction 2020 4K",
                type = ContentType.VOD, releaseDate = "2020")),
            series = listOf(StreamItem(id = "2", name = "Breaking Bad",
                type = ContentType.SERIES, releaseDate = "2008")),
        )
        val matched = Featured.match(
            popular.map { if (it.name == "Breaking Bad") it.copy(isSeries = true) else it },
            catalog, hideAdult = true, dayOfYear = 1,
        )
        assertEquals(listOf("1", "2"), matched.map { it.id })
    }

    @Test fun staleCachedFeaturedPaintsInstantly() {
        val hero = listOf(StreamItem(id = "9", name = "Extraction",
            type = ContentType.VOD))
        // Day-old selection (featuredDay far in the past) still paints:
        // no day check may empty the hero on open (v1.2.10).
        val snap = HomeSnapshot(profileId = "p1", hero = hero,
            featuredDay = 1, heroIsFeatured = true, hideAdult = false)
        assertEquals(hero, Featured.cachedHero(snap, "p1", hideAdult = false))
        // Adult-lock mismatch (background re-lock flips hideAdult
        // vs the snapshot) must NOT blank Featured on return
        // (Mohammed 2026-12-28): non-adult titles still paint,
        // adult titles are filtered by current rules.
        assertEquals(hero, Featured.cachedHero(snap, "p1", hideAdult = true))
        val adultSnap = snap.copy(
            hero = hero + StreamItem(id = "10", name = "Adult",
                type = ContentType.VOD, isAdult = true),
        )
        assertEquals(hero, Featured.cachedHero(adultSnap, "p1", hideAdult = true))
        // Wrong profile / rating fallback / no cache stay empty
        // (skeleton only on true first launch).
        assertTrue(Featured.cachedHero(snap, "other", false).isEmpty())
        assertTrue(Featured.cachedHero(
            snap.copy(heroIsFeatured = false), "p1", false).isEmpty())
        assertTrue(Featured.cachedHero(null, "p1", false).isEmpty())
    }

    @Test fun moreLikeThisRanksActionThrillerAboveComedy() {
        fun item(id: String, name: String, genre: String, cast: String = "",
                 plot: String = "", year: String = "2020") = StreamItem(
            id = id, name = name, type = ContentType.VOD, genre = genre,
            cast = cast, plot = plot, releaseDate = year, rating = 7.0,
        )
        val extraction = item("0", "Extraction", "Action, Thriller",
            cast = "Chris Hemsworth",
            plot = "A mercenary rescue mission in the city")
        val pool = listOf(
            extraction,
            item("1", "Extraction 2", "Action, Thriller",
                cast = "Chris Hemsworth", year = "2023"),
            item("2", "City Rescue", "Action, Thriller",
                plot = "A mercenary rescue mission"),
            item("3", "Funny Wedding", "Comedy, Romance",
                cast = "Chris Hemsworth"),
            item("4", "Quiet Drama", "Drama"),
            item("5", "Space War", "Action, Sci-Fi", year = "1995"),
        )
        val ids = CatalogQuery.similar(extraction, pool).map { it.id }
        // Franchise sequel first, action-thriller next; comedy/drama
        // (genre mismatch) excluded entirely despite shared cast.
        assertEquals(listOf("1", "2", "5"), ids)
    }

    @Test fun featuredPrefersFhdOver4k() {
        val popular = listOf(Featured.PopularTitle("Extraction", 2020, false))
        val catalog = Catalog(vod = listOf(
            StreamItem(id = "4k", name = "Extraction 2020 4K",
                type = ContentType.VOD, releaseDate = "2020", rating = 9.0),
            StreamItem(id = "fhd", name = "Extraction 2020 FHD",
                type = ContentType.VOD, releaseDate = "2020", rating = 7.0),
        ))
        val matched = Featured.match(popular, catalog, hideAdult = true, dayOfYear = 1)
        assertEquals(listOf("fhd"), matched.map { it.id })
    }
}

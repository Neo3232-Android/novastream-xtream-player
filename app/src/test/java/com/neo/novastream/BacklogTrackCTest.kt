package com.neo.novastream

import com.neo.novastream.data.Catalog
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.FavGroup
import com.neo.novastream.data.Featured
import com.neo.novastream.data.SmartCollections
import com.neo.novastream.data.SortMode
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TmdbRatings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Track C backlog: catalog races, rating sort, person search,
 *  browse category trap, My List groups, Featured, dedupe. */
class BacklogTrackCTest {

    private fun item(
        id: String,
        name: String,
        type: ContentType = ContentType.VOD,
        rating: Double = 0.0,
        added: Long = 0L,
        releaseDate: String = "",
    ) = StreamItem(
        id = id, name = name, type = type, rating = rating,
        added = added, releaseDate = releaseDate,
        icon = "https://img.example/x.jpg",
    )

    // ---- Catalog cancel/delete races ----

    @Test fun staleLoadGenerationCannotActAfterCancelOrNewLoad() {
        val guard = CatalogQuery.CatalogLoadGuard()
        val first = guard.begin()
        assertTrue(guard.isCurrent(first))
        // Cancel/delete/clear invalidates without a new load.
        guard.invalidate()
        assertFalse(guard.isCurrent(first))
        // A newer load supersedes the previous one.
        val second = guard.begin()
        val third = guard.begin()
        assertFalse(guard.isCurrent(second))
        assertTrue(guard.isCurrent(third))
    }

    // ---- Rating sort beyond cached ----

    @Test fun ratingSortKnownFirstUnknownByServerHint() {
        val known = item("known", "Known Film", rating = 1.0)
        val unknownHigh = item("uh", "Unknown High", rating = 95.0)
        val unknownLow = item("ul", "Unknown Low", rating = 40.0)
        TmdbRatings.resolved[TmdbRatings.cacheKey(known)] = "5.0"
        try {
            val sorted = CatalogQuery.filterAndSort(
                listOf(unknownLow, unknownHigh, known),
                null, "", SortMode.RATING, false,
            )
            // Known 5.0 stays above unknown titles (server rating is
            // only an ordering hint among unknowns, never displayed
            // and never above a real rating); unknowns order by it
            // instead of arbitrary catalog order.
            assertEquals(listOf("known", "uh", "ul"), sorted.map { it.id })
        } finally {
            TmdbRatings.resolved.remove(TmdbRatings.cacheKey(known))
        }
    }

    // ---- Search person ----

    @Test fun rankPeopleMatchesTyposAndTokenOrder() {
        val people = listOf(
            CatalogQuery.PersonHit("Karim Abdel Aziz", titleCount = 12),
            CatalogQuery.PersonHit("Karim Mahmoud", titleCount = 3),
            CatalogQuery.PersonHit("Mona Zaki", titleCount = 20),
            CatalogQuery.PersonHit("karim abdel aziz", titleCount = 1),
        )
        val hits = CatalogQuery.rankPeople(people, "Karim Abdel")
        assertEquals("Karim Abdel Aziz", hits.first().name)
        assertEquals(12, hits.first().titleCount)
        // Duplicate person keys collapse to one hit.
        assertEquals(1, hits.count { it.name.contains("Aziz") })
        // Token order and a typo still find the person.
        assertEquals(
            "Karim Abdel Aziz",
            CatalogQuery.rankPeople(people, "Aziz Karim").first().name,
        )
        assertTrue(CatalogQuery.rankPeople(people, "zzzz").isEmpty())
        assertTrue(CatalogQuery.rankPeople(people, "").isEmpty())
    }

    @Test fun actorSearchArabicLatinAndDirectorSlots() {
        // Arabic spelling of a Latin p/v name matches by skeleton.
        assertTrue(CatalogQuery.personMatches("براد بيت", "Brad Pitt"))
        assertEquals(
            CatalogQuery.personSkeleton("Brad Pitt"),
            CatalogQuery.personSkeleton("براد بيت"),
        )
        val people = listOf(
            CatalogQuery.PersonHit("Brad Pitt", titleCount = 2),
            CatalogQuery.PersonHit("Bradley Cooper", titleCount = 50),
        )
        assertEquals(
            "Brad Pitt",
            CatalogQuery.rankPeople(people, "براد بيت").first().name,
        )
        // Director survives a cast list longer than the old cap.
        val cast = (1..14).joinToString(", ") { "Actor Number$it" }
        val item = StreamItem(
            id = "1", name = "Film", icon = "", categoryId = "1",
            type = ContentType.VOD, cast = cast,
            director = "Famous Director",
        )
        val catalog = Catalog(
            vod = listOf(item), fetchedAt = 1L,
        )
        val index = CatalogQuery.buildPeopleIndex(catalog)
        assertEquals(
            listOf("1"),
            index.titlesFor("Famous Director", false).map { it.id },
        )
        assertEquals(
            listOf("1"),
            index.titlesFor("Actor Number12", false).map { it.id },
        )
    }

    // ---- Browse category trap ----

    @Test fun staleCategorySelectionFallsBackToAll() {
        assertEquals(
            "3",
            CatalogQuery.validCategorySelection("3", listOf("1", "3")),
        )
        // Hidden / adult-locked / refresh-removed category -> All.
        assertEquals(
            null,
            CatalogQuery.validCategorySelection("3", listOf("1", "2")),
        )
        assertEquals(null, CatalogQuery.validCategorySelection(null, listOf("1")))
        assertEquals(null, CatalogQuery.validCategorySelection("3", emptyList()))
    }

    // ---- My List groups ----

    @Test fun groupNameTakenIsPerProfileAndCaseInsensitive() {
        val groups = listOf(
            FavGroup(id = "g1", profileId = "p1", name = "Family"),
            FavGroup(id = "g2", profileId = "p2", name = "Kids"),
        )
        assertTrue(CatalogQuery.groupNameTaken(groups, "p1", " family "))
        assertFalse(CatalogQuery.groupNameTaken(groups, "p1", "Kids"))
        assertFalse(
            CatalogQuery.groupNameTaken(groups, "p1", "Family", exceptId = "g1"),
        )
        assertTrue(CatalogQuery.groupNameTaken(groups, "p1", "  "))
    }

    @Test fun toggleGroupItemRemovesLegacyDuplicates() {
        val groups = listOf(
            FavGroup(
                id = "g1", profileId = "p1", name = "Family",
                itemKeys = listOf("VOD_1", "VOD_1", "VOD_2"),
            ),
        )
        val removed = CatalogQuery.toggleGroupItem(groups, "g1", "VOD_1")
        assertEquals(listOf("VOD_2"), removed[0].itemKeys)
        val added = CatalogQuery.toggleGroupItem(removed, "g1", "VOD_3")
        assertEquals(listOf("VOD_2", "VOD_3"), added[0].itemKeys)
    }

    // ---- Featured matching ----

    @Test fun featuredPrefersExactYearOverUndatedFhdRemake() {
        val popular = listOf(Featured.PopularTitle("Dune", 2021, false))
        val catalog = Catalog(
            vod = listOf(
                item("undated-fhd", "Dune FHD", rating = 9.0),
                item(
                    "exact-4k", "Dune 2021 4K", rating = 7.0,
                    releaseDate = "2021",
                ),
                item(
                    "exact-fhd", "Dune 2021 FHD", rating = 6.0,
                    releaseDate = "2021",
                ),
            ),
        )
        val matched = Featured.match(popular, catalog, true, dayOfYear = 1, ratingOf = { 8.0 })
        assertEquals(listOf("exact-fhd"), matched.map { it.id })
    }

    @Test fun featuredShowsDuplicatePopularTitleOnce() {
        val popular = listOf(
            Featured.PopularTitle("Dune", 2021, false),
            Featured.PopularTitle("Dune", 1984, false),
            Featured.PopularTitle("Dune", 2021, false),
        )
        val catalog = Catalog(
            vod = listOf(
                item("a", "Dune 2021 FHD", releaseDate = "2021"),
                item("b", "Dune 1984 FHD", releaseDate = "1984"),
            ),
        )
        val matched = Featured.match(popular, catalog, true, dayOfYear = 1, ratingOf = { 8.0 })
        assertEquals(listOf("a"), matched.map { it.id })
    }

    // ---- Dedupe consistency: FHD, never 4K ----

    @Test fun qualityRankIsTokenBasedAndShared() {
        assertEquals(0, CatalogQuery.qualityRank("Movie 1080"))
        assertEquals(0, CatalogQuery.qualityRank("Movie [FHD]"))
        assertEquals(1, CatalogQuery.qualityRank("Movie 720"))
        assertEquals(4, CatalogQuery.qualityRank("Movie 2160"))
        assertEquals(4, CatalogQuery.qualityRank("Movie 4K HEVC"))
        // "Mahdi" contains "hd" as a substring but is not an HD tag.
        assertEquals(3, CatalogQuery.qualityRank("Mahdi"))
        assertEquals(
            CatalogQuery.qualityRank("Movie 1080"),
            SmartCollections.qualityRank("Movie 1080"),
        )
    }

    @Test fun dedupeKeepsFhdAndSeparatesRemakes() {
        val deduped = CatalogQuery.dedupeByTitle(
            listOf(
                item("4k", "Dune 2021 4K", releaseDate = "2021"),
                item("fhd", "Dune FHD"), // year-less twin still collapses
                item("remake", "Dune 1984 FHD", releaseDate = "1984"),
                item("other", "Arrival 2016 4K", releaseDate = "2016"),
            ),
        )
        assertEquals(listOf("fhd", "remake", "other"), deduped.map { it.id })
    }

    @Test fun actorDedupeNeverKeeps4kWhenLighterExists() {
        val deduped = CatalogQuery.dedupeActorTitles(
            listOf(
                item("4k", "Heat 1995 2160p", releaseDate = "1995"),
                item("hd", "Heat 1995 720", releaseDate = "1995"),
            ),
        )
        assertEquals(listOf("hd"), deduped.map { it.id })
    }
}

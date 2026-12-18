package com.neo.novastream

import com.neo.novastream.data.Catalog
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.StreamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Search inverted index equivalence gate: indexed results must be
 * exactly the scan results (ids and order) across every match
 * tier, or the index does not ship.
 */
class StructuralPhase4SearchIndexTest {
    private fun item(
        id: Int,
        name: String,
        type: ContentType = ContentType.VOD,
        rating: Double = 7.0,
        added: Long = id.toLong(),
        adult: Boolean = false,
        year: String = "",
    ) = StreamItem(
        id = id.toString(), name = name, type = type, rating = rating,
        added = added, isAdult = adult,
        releaseDate = if (year.isBlank()) "" else "$year-01-01",
    )

    private val vod = listOf(
        item(1, "The Avengers 2012 4K", rating = 8.0, year = "2012").copy(categoryId = "cat1"),
        item(2, "Captain America: The First Avenger", year = "2011"),
        item(5, "Ghosted 4K 2023", year = "2023"),
        item(6, "The Dark Knight", rating = 9.0, year = "2008"),
        item(7, "Phantom Thread", year = "2017"),
        item(9, "Avengers: Age of Ultron", rating = 7.5, year = "2015"),
        item(10, "Adult Avengers XXX", adult = true),
        item(11, "الشبيهان السوري", year = "2024"),
        item(12, "Breaking Bad", year = "2008"),
        item(13, "Knight and Day", rating = 6.0),
        item(14, "The Knight", rating = 6.0, added = 13L),
    )
    private val series = listOf(
        item(3, "Matlock", ContentType.SERIES),
        item(4, "Breaking Bad", ContentType.SERIES, rating = 9.5),
        item(15, "House of the Dragon", ContentType.SERIES),
    )
    private val live = listOf(
        item(8, "beIN Sports 1 HD", ContentType.LIVE),
        item(16, "beIN Movies Premiere", ContentType.LIVE),
    )
    private val catalog = Catalog(live = live, vod = vod, series = series)
    private val index = CatalogQuery.buildSearchIndex(catalog)

    private fun assertEquivalent(
        type: ContentType,
        items: List<StreamItem>,
        query: String,
        hideAdult: Boolean = false,
        limit: Int = 500,
        hiddenKeys: Set<String> = emptySet(),
    ) {
        val scan = CatalogQuery.smartSearch(
            items, query, hideAdult, limit, hiddenKeys,
        ).map { it.id }
        val indexed = CatalogQuery.searchIndexed(
            index, type, query, hideAdult, limit, hiddenKeys,
        )!!.map { it.id }
        assertEquals("query=$query type=$type", scan, indexed)
    }

    @Test fun indexedEqualsScanAcrossTiers() {
        val queries = listOf(
            "avengers", "avengrs", "avnegers", "capten america",
            "captainamerica", "dark knight", "dark knigth", "knight",
            "kni", "ghostd", "fantom thread", "phantom", "breakingbad",
            "breakngbad", "breaking bad", "braking bad", "matlok",
            "matlockk", "bein sports", "bein", "house dragon",
            "الشبيهان", "zzzzqqqq", "the", "a", "age ultron",
            "first avenger", "knight day",
        )
        for (query in queries) {
            assertEquivalent(ContentType.VOD, vod, query)
            assertEquivalent(ContentType.SERIES, series, query)
            assertEquivalent(ContentType.LIVE, live, query)
        }
    }

    @Test fun indexedEqualsScanWithVisibilityAndLimit() {
        assertEquivalent(ContentType.VOD, vod, "avengers", hideAdult = true)
        assertEquivalent(
            ContentType.VOD, vod, "avengers",
            hiddenKeys = setOf("VOD_cat1"),
        )
        assertEquivalent(ContentType.VOD, vod, "knight", limit = 1)
        assertEquivalent(ContentType.VOD, vod, "the", limit = 2)
    }

    @Test fun indexedFilterAppliesBeforeLimit() {
        val indexed = CatalogQuery.searchIndexed(
            index, ContentType.VOD, "avengers", hideAdult = false,
            limit = 1,
        ) { CatalogQuery.yearOf(it) == 2015 }!!.map { it.id }
        assertEquals(listOf("9"), indexed)
    }

    @Test fun indexedCancellationReturnsEmpty() {
        val many = (1..5_000).map { item(it, "Movie Number $it") }
        val bigIndex = CatalogQuery.buildSearchIndex(
            Catalog(vod = many),
        )
        val cancelled = CatalogQuery.searchIndexed(
            bigIndex, ContentType.VOD, "movie", hideAdult = false,
            shouldContinue = { false },
        )
        assertTrue(cancelled!!.isEmpty())
    }

    @Test fun indexedEqualsScanAtScale() {
        val many = (1..3_000).map {
            item(it, "Movie Number $it", rating = (it % 10).toDouble())
        } + vod
        val bigCatalog = Catalog(vod = many)
        val bigIndex = CatalogQuery.buildSearchIndex(bigCatalog)
        for (query in listOf("movie number 42", "avengrs", "knight")) {
            val scan = CatalogQuery.smartSearch(many, query, false)
                .map { it.id }
            val indexed = CatalogQuery.searchIndexed(
                bigIndex, ContentType.VOD, query, false,
            )!!.map { it.id }
            assertEquals(query, scan, indexed)
        }
        assertTrue(bigIndex.entryCount == many.size)
        assertTrue(bigIndex.vocabularySize > 0)
    }
}

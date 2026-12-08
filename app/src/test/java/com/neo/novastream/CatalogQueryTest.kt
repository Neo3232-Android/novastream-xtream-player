package com.neo.novastream

import com.neo.novastream.data.Catalog
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.SortMode
import com.neo.novastream.data.StreamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogQueryTest {

    @Test
    fun `percent ratings normalize to ten scale`() {
        assertEquals(6.7, CatalogQuery.normalizeRating(67.0), 0.001)
        assertEquals(10.0, CatalogQuery.normalizeRating(100.0), 0.001)
        assertEquals(10.0, CatalogQuery.normalizeRating(250.0), 0.001)
        assertEquals(7.3, CatalogQuery.normalizeRating(7.3), 0.001)
        assertEquals(0.0, CatalogQuery.normalizeRating(0.0), 0.001)
        assertEquals(0.0, CatalogQuery.normalizeRating(-5.0), 0.001)
        assertEquals(0.0, CatalogQuery.normalizeRating(Double.NaN), 0.001)
    }

    private fun item(id: Int, name: String, cat: String = "1", rating: Double = 0.0) =
        StreamItem(id = id.toString(), name = name, categoryId = cat,
            type = ContentType.VOD, rating = rating, added = id.toLong())

    @Test
    fun `filter and sort over a 60k catalog`() {
        val items = (1..60_000).map { i ->
            item(i, if (i % 1000 == 0) "Needle $i" else "Movie $i",
                cat = (i % 10).toString(), rating = (i % 100).toDouble())
        }
        val byName = CatalogQuery.filterAndSort(items, null, "", SortMode.NAME, false)
        assertEquals(60_000, byName.size)
        assertTrue(byName.first().name <= byName.last().name)

        val byRating = CatalogQuery.filterAndSort(items, null, "", SortMode.RATING, false)
        assertEquals(10.0, CatalogQuery.normalizeRating(byRating.first().rating), 0.001)

        val needles = CatalogQuery.filterAndSort(items, null, "needle", SortMode.NAME, false)
        assertEquals(60, needles.size)

        val oneCat = CatalogQuery.filterAndSort(items, "3", "", SortMode.RECENT, false)
        assertEquals(6_000, oneCat.size)
        assertTrue(oneCat.all { it.categoryId == "3" })
        assertTrue(oneCat.first().added > oneCat.last().added)
    }

    @Test
    fun `adult items hidden when requested`() {
        val items = listOf(item(1, "Family Film"), item(2, "Adult XXX Channel"))
        assertEquals(1, CatalogQuery.filterAndSort(items, null, "", SortMode.NAME, true).size)
        assertEquals(2, CatalogQuery.filterAndSort(items, null, "", SortMode.NAME, false).size)
        assertEquals(1, CatalogQuery.search(items, "film", true).size)
    }

    @Test
    fun `hero picks top rated without full sort and counts respect adult filter`() {
        val vod = (1..5_000).map { item(it, "M$it", rating = (it % 97).toDouble()) }
        val catalog = Catalog(vod = vod, live = listOf(item(1, "Adult XXX")))
        val hero = CatalogQuery.heroItems(catalog, hideAdult = true)
        assertEquals(5, hero.size)
        assertTrue(hero.zipWithNext().all {
            CatalogQuery.normalizeRating(it.first.rating) >=
                CatalogQuery.normalizeRating(it.second.rating)
        })
        assertEquals(Triple(0, 5_000, 0), CatalogQuery.visibleCounts(catalog, true))
        assertEquals(Triple(1, 5_000, 0), CatalogQuery.visibleCounts(catalog, false))
        assertEquals(5_001, CatalogQuery.itemIndex(catalog).size)
    }
}

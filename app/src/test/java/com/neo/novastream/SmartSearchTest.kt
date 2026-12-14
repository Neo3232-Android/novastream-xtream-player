package com.neo.novastream

import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.SortMode
import com.neo.novastream.data.StreamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.2.4: smart fuzzy search — no misspelling stops it. */
class SmartSearchTest {

    private fun item(id: Int, name: String, type: ContentType = ContentType.VOD) =
        StreamItem(id = id.toString(), name = name, type = type, rating = 7.0)

    private val catalog = listOf(
        item(1, "The Avengers 2012 4K"),
        item(2, "Captain America: The First Avenger"),
        item(3, "Matlock", ContentType.SERIES),
        item(4, "Breaking Bad", ContentType.SERIES),
        item(5, "Ghosted 4K 2023"),
        item(6, "The Dark Knight"),
        item(7, "Phantom Thread"),
        item(8, "beIN Sports 1 HD", ContentType.LIVE),
    )

    private fun topId(query: String): String? =
        CatalogQuery.smartSearch(catalog, query, hideAdult = false)
            .firstOrNull()?.id

    @Test
    fun `misspellings still find titles`() {
        assertEquals("1", topId("avengrs"))          // missing letter
        assertEquals("2", topId("capten america"))   // missing letter
        assertEquals("3", topId("matlok"))           // missing letter
        assertEquals("4", topId("braking bad"))      // wrong letter
        assertEquals("1", topId("avnegers"))         // transposition
        assertEquals("6", topId("dark knigth"))      // transposition
        assertEquals("4", topId("breakingbad"))      // missing space
        assertEquals("2", topId("captainamerica"))   // missing space
        assertEquals("5", topId("ghostd"))           // missing letter
        assertEquals("7", topId("fantom thread"))    // phonetic ph->f
        assertEquals("3", topId("matlockk"))         // extra letter
        assertEquals("8", topId("bein sports"))      // live channel
    }

    @Test
    fun `exact match ranks above fuzzy`() {
        val results = CatalogQuery.smartSearch(catalog, "avengers", false)
        assertEquals("1", results.first().id)
        val exact = CatalogQuery.smartMatchScore("breaking bad", "Breaking Bad")!!
        val fuzzy = CatalogQuery.smartMatchScore("braking bad", "Breaking Bad")!!
        assertTrue(exact > fuzzy)
        assertNull(CatalogQuery.smartMatchScore("zzzzqqqq", "Breaking Bad"))
    }

    @Test
    fun `did you mean only for fuzzy corrections`() {
        val fuzzyResults = CatalogQuery.smartSearch(catalog, "braking bad", false)
        assertEquals(
            "Breaking Bad",
            CatalogQuery.didYouMean("braking bad", fuzzyResults),
        )
        val exactResults = CatalogQuery.smartSearch(catalog, "breaking bad", false)
        assertNull(CatalogQuery.didYouMean("breaking bad", exactResults))
    }

    @Test
    fun `back from sections goes home home exits`() {
        assertEquals("HOME", CatalogQuery.backDestination("VOD"))
        assertEquals("HOME", CatalogQuery.backDestination("LIVE"))
        assertEquals("HOME", CatalogQuery.backDestination("SERIES"))
        assertEquals("HOME", CatalogQuery.backDestination("SEARCH"))
        assertEquals("HOME", CatalogQuery.backDestination("DOWNLOADS"))
        assertEquals("HOME", CatalogQuery.backDestination("SETTINGS"))
        assertNull(CatalogQuery.backDestination("HOME"))
    }

    @Test
    fun `poster aspect reserved and clamped`() {
        assertEquals(2f / 3f, CatalogQuery.posterAspect(0, 0), 0.001f)
        assertEquals(0.666f, CatalogQuery.posterAspect(400, 600), 0.01f)
        assertEquals(1.8f, CatalogQuery.posterAspect(2000, 500), 0.001f)
        assertEquals(0.5f, CatalogQuery.posterAspect(200, 1000), 0.001f)
    }

    @Test
    fun `closest matches recover partial titles instead of dead end`() {
        val pool = listOf(
            item(20, "House of the Dragon", ContentType.SERIES),
            item(21, "The Witcher", ContentType.SERIES),
            item(22, "Vikings", ContentType.SERIES),
        )
        // Strict every-token search cannot match "Game of Thrones"
        // here; closest recovery still surfaces the nearest title.
        assertTrue(
            CatalogQuery.smartSearch(pool, "Game of Thrones", false).isEmpty(),
        )
        val closest = CatalogQuery.closestSearch(
            pool, "Game of Thrones", hideAdult = false,
        )
        assertEquals("20", closest.first().id)
        // Even a gibberish query returns visible titles, never empty.
        assertTrue(
            CatalogQuery.closestSearch(pool, "zzzzqqqq", false).isNotEmpty(),
        )
    }

    @Test
    fun `closest matches fold arabic and latin and respect year`() {
        val pool = listOf(
            StreamItem(
                id = "30", name = "الشبيهان السوري", type = ContentType.SERIES,
                releaseDate = "2024-01-01",
            ),
            StreamItem(
                id = "31", name = "Breaking Bad", type = ContentType.SERIES,
                releaseDate = "2008-01-01",
            ),
        )
        val arabic = CatalogQuery.closestSearch(
            pool, "الشبيهان", hideAdult = false,
        )
        assertEquals("30", arabic.first().id)
        val filtered = CatalogQuery.closestFiltered(
            pool, "breaking", hideAdult = false, year = 2024,
        )
        assertEquals(listOf("30"), filtered.map { it.id })
    }

    @Test
    fun `browse filter uses smart search`() {
        val results = CatalogQuery.filterAndSort(
            catalog, null, "matlok", SortMode.RECENT, hideAdult = false,
        )
        assertEquals(listOf("3"), results.map { it.id })
        val filtered = CatalogQuery.searchFiltered(
            catalog, "avengrs", hideAdult = false,
        )
        assertEquals("1", filtered.first().id)
    }
}

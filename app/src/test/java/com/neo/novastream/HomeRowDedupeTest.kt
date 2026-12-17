package com.neo.novastream

import com.neo.novastream.data.Catalog
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.Category
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.ImdbRatings
import com.neo.novastream.data.SmartCollections
import com.neo.novastream.data.StreamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Mohammed, 2026-12-17: "Breaking Bad" and "Breaking Bad 4K" sat
 * side by side in Top Rated, and "Fight for My Way 2026" repeated
 * in row after row. Home rows now collapse quality copies inside
 * a row and cap a title at 2 Home rows total.
 */
class HomeRowDedupeTest {

    private fun series(
        id: String,
        name: String,
        genre: String = "Drama",
        release: String = "2026-01-01",
        added: Long = 0L,
    ) = StreamItem(
        id = id, name = name, genre = genre, releaseDate = release,
        categoryId = "1", type = ContentType.SERIES, added = added,
    )

    @Test
    fun topRatedCollapsesQualityCopiesAndBackfills() {
        val breakingBad = series("1", "Breaking Bad", release = "2008")
        val breakingBad4k = series("2", "Breaking Bad 4K", release = "2008")
        val others = (3..30).map {
            series("$it", "Show $it", release = "2010")
        }
        val catalog = Catalog(series = listOf(breakingBad, breakingBad4k) + others)
        val imdbCache = buildMap {
            put(ImdbRatings.cacheKey(breakingBad), "9.5|tt0903747")
            for (item in others) {
                put(ImdbRatings.cacheKey(item), "8.0|tt00000${item.id}")
            }
        }
        val home = CatalogQuery.homeDerived(
            catalog, hideAdult = false, dayOfYear = 1, imdbCache = imdbCache,
        )
        val names = home.topRated.map { it.name }
        assertEquals(1, names.count { it.startsWith("Breaking Bad") })
        assertTrue(names.none { it.contains("4K") })
        // Backfilled from the pool instead of shrinking the row.
        assertEquals(20, home.topRated.size)
        assertEquals("Breaking Bad", names.first())
    }

    @Test
    fun smartRowsCapRepeatsAcrossRows() {
        // Newest title, Comedy + Drama + 2020s: qualifies for many
        // rows and sorts first in each without the cap.
        val fight = series(
            "999", "Fight for My Way 2026",
            genre = "Comedy / Drama", added = 9_999L,
        )
        val drama = (1..25).map {
            series("d$it", "Drama Show $it", genre = "Drama", added = it.toLong())
        }
        val comedy = (1..25).map {
            series("c$it", "Comedy Show $it", genre = "Comedy", added = it.toLong())
        }
        val catalog = Catalog(
            seriesCategories = listOf(Category("1", "Series", ContentType.SERIES)),
            series = listOf(fight) + drama + comedy,
        )
        val rows = SmartCollections.build(catalog, hideAdult = false)
        val appearances = rows.count { row ->
            row.items.any { it.name.startsWith("Fight for My Way") }
        }
        assertTrue(
            "Fight appeared in $appearances smart rows",
            appearances <= SmartCollections.MAX_HOME_REPEATS,
        )
        // Already in Recently Added: only one smart row may add it.
        val seeded = SmartCollections.build(
            catalog, hideAdult = false,
            alreadyShown = SmartCollections.shownCounts(listOf(listOf(fight))),
        )
        val seededAppearances = seeded.count { row ->
            row.items.any { it.name.startsWith("Fight for My Way") }
        }
        assertTrue(
            "Fight appeared in $seededAppearances seeded smart rows",
            seededAppearances <= 1,
        )
        // Rows still fill with other titles.
        assertTrue(rows.all { it.items.size >= 8 })
    }

    @Test
    fun limitRepeatsCleansRestoredSnapshotRows() {
        val bb = series("1", "Breaking Bad", release = "2008")
        val bb4k = series("2", "Breaking Bad 4K", release = "2008")
        val fillers = (3..14).map { series("$it", "Show $it") }
        val rows = listOf(
            SmartCollections.Collection("Top", listOf(bb, bb4k) + fillers),
            SmartCollections.Collection("Drama", listOf(bb) + fillers),
            SmartCollections.Collection("Comedy", listOf(bb) + fillers),
        )
        val cleaned = SmartCollections.limitRepeats(rows)
        // Quality copy collapsed inside the row.
        assertEquals(
            1,
            cleaned[0].items.count { it.name.startsWith("Breaking Bad") },
        )
        // Title capped across rows.
        val appearances = cleaned.count { row ->
            row.items.any { it.name.startsWith("Breaking Bad") }
        }
        assertTrue(appearances <= SmartCollections.MAX_HOME_REPEATS)
    }
}

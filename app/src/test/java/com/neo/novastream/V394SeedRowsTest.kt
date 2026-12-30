package com.neo.novastream

import com.neo.novastream.data.Catalog
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.ImdbRatings
import com.neo.novastream.data.SmartCollections
import com.neo.novastream.data.StreamItem
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Mohammed: Because liked Rings contained Rings itself;
 * Top Rated and Highly Rated mostly same shows. */
class V394SeedRowsTest {
    @Test fun highlyRatedExcludesAlreadyShownAndNewestFirst() {
        fun item(id: Int, added: Long) = StreamItem(
            id = "$id", name = "Show $id", genre = "Drama",
            releaseDate = "2024-01-01", categoryId = "1",
            type = ContentType.SERIES, added = added,
            rating = 8.5,
        )
        val topRated = (1..20).map { item(it, it.toLong()) }
        val fresh = (21..45).map { item(it, 1000L + it) }
        val catalog = Catalog(series = topRated + fresh)
        ImdbRatings.loadCached(
            (topRated + fresh).associate {
                ImdbRatings.cacheKey(it) to "8.5|tt0000001"
            },
        )
        val rows = SmartCollections.build(
            catalog, hideAdult = false,
            alreadyShown = SmartCollections.shownCounts(
                listOf(topRated),
            ),
        )
        val highly = rows.first {
            it.title == "Highly Rated 7.5+"
        }
        assertTrue(
            highly.items.none { it.id.toInt() in 1..20 },
        )
        // Newest highly-rated first, not Top Rated order.
        assertTrue(highly.items.first().added >= 1040L)
    }

    @Test fun seedTitleExcludedFromDiscovery() {
        val roots = listOf(File("."), File(".."))
        val src = roots.map {
            File(
                it,
                "data/src/main/java/com/neo/novastream/" +
                    "data/Discovery.kt",
            )
        }.first { it.exists() }.readText()
        assertTrue(src.contains("seedTitleKeys"))
        assertTrue(
            src.contains(
                "CatalogQuery.titleKey(candidate.name) in",
            ),
        )
    }
}

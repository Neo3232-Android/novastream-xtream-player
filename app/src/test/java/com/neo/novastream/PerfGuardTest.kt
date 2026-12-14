package com.neo.novastream

import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.SortMode
import com.neo.novastream.data.StreamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Performance guards (Track E) at Mohammed's real catalog scale
 * (~32.6k movies). Bounds are deliberately generous — these catch
 * order-of-magnitude regressions (full sorts with per-comparison
 * normalisation, quadratic scans, index rebuilds on the hot path),
 * not CI noise. Home derivation is guarded separately in HomePerfTest.
 * Each test warms up on a slice first so JIT/classloading is not
 * charged to the measured run.
 */
class PerfGuardTest {

    private fun movies(): List<StreamItem> = (1..32_581).map {
        StreamItem(
            id = it.toString(),
            name = "Movie Number $it 4K ${1990 + it % 35}",
            type = ContentType.VOD,
            categoryId = "${it % 60}",
            rating = (it % 100) / 10.0,
            added = 1_700_000_000L + it,
            cast = "Actor ${it % 5000}, Actress ${it % 7000}",
            genre = listOf("Action", "Drama", "Comedy", "Science Fiction")[it % 4],
            releaseDate = "${1990 + it % 35}-01-01",
        )
    }

    private fun <T> timedMs(label: String, block: () -> T): Pair<T, Long> {
        val startNs = System.nanoTime()
        val result = block()
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000
        println("$label: ${elapsedMs}ms")
        return result to elapsedMs
    }

    @Test
    fun `smart search over 32k movies is bounded`() {
        val items = movies()
        CatalogQuery.smartSearch(items.take(2_000), "movie number 42", false)
        val (results, elapsedMs) = timedMs("smartSearch 32k") {
            CatalogQuery.smartSearch(items, "movie number 42", false)
        }
        assertTrue("smartSearch took ${elapsedMs}ms", elapsedMs < 5_000)
        assertTrue(results.isNotEmpty())
        assertTrue(results.size <= 500)
    }

    @Test
    fun `filter and sort over 32k movies is bounded for every sort mode`() {
        val items = movies()
        for (sort in SortMode.entries) {
            CatalogQuery.filterAndSort(items.take(2_000), null, "", sort, false)
            val (results, elapsedMs) = timedMs("filterAndSort $sort 32k") {
                CatalogQuery.filterAndSort(items, null, "", sort, false)
            }
            assertTrue("filterAndSort $sort took ${elapsedMs}ms", elapsedMs < 5_000)
            assertEquals(items.size, results.size)
        }
    }

    @Test
    fun `similarFast over 32k movies is bounded and capped`() {
        val items = movies()
        val seed = items[1_000]
        CatalogQuery.similarFast(seed, items.take(2_000))
        val (results, elapsedMs) = timedMs("similarFast 32k") {
            CatalogQuery.similarFast(seed, items)
        }
        assertTrue("similarFast took ${elapsedMs}ms", elapsedMs < 5_000)
        assertTrue(results.isNotEmpty())
        assertTrue(results.size <= 18)
        assertTrue(results.none { it.id == seed.id && it.type == seed.type })
    }
}

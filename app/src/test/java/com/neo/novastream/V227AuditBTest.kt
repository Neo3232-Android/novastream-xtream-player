package com.neo.novastream

import com.neo.novastream.data.ContentType
import com.neo.novastream.data.Discovery
import com.neo.novastream.data.HomeDiscoveryCache
import com.neo.novastream.data.BrowseWindow
import com.neo.novastream.data.ArtPrefetch
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TasteSeed
import com.neo.novastream.ui.BrowseResultCache
import com.neo.novastream.ui.BrowseUiState
import com.neo.novastream.ui.UiState
import com.neo.novastream.ui.sameAs
import com.neo.novastream.ui.toRootSlice
import com.neo.novastream.data.SortMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Audit B cold-scroll (v1.2.227): Home discovery single-pass
 * + cache, browse-order bounded poster prewarm, root slice
 * distinctness, safe browse caps.
 */
class V227AuditBTest {

    private fun item(
        id: String,
        name: String,
        genre: String = "Drama",
        cast: String = "",
        director: String = "",
        icon: String = "",
        type: ContentType = ContentType.VOD,
    ) = StreamItem(
        id = id, name = name, genre = genre, cast = cast,
        director = director, icon = icon, type = type,
        categoryId = "1", rating = 7.0,
    )

    @Test
    fun homeDiscoveryBuildsPersonRowsInOnePass() {
        // More actor titles than the 18-title recommendation
        // row can claim, so the actor row still fills after
        // cross-row dedupe (as on a real catalog).
        val pool = (1..30).map {
            item(
                "$it", "Actor Film $it",
                cast = "Ada Star, Someone Else",
                director = "Dee Director",
            )
        } + (11..18).map {
            item("$it", "Other Film $it", genre = "Comedy")
        }
        val result = Discovery.homeDiscovery(
            positiveSeeds = listOf(
                TasteSeed(
                    name = "Seed Film", type = ContentType.VOD,
                    genre = "Drama", cast = "Ada Star",
                    director = "Dee Director", categoryId = "1",
                    weight = 3.0, reasonPrefix = "Because you liked",
                ),
            ),
            pool = pool,
            actorNames = listOf("Ada Star"),
            directorNames = listOf("Dee Director"),
            nowMs = 1_700_000_000_000L,
        )
        assertTrue(result.recommendations.isNotEmpty())
        val titles = result.personalizedRows.map { it.first }
        // Actor row wins its titles; director row then has no
        // unused matches left (cross-row dedupe, as before).
        assertTrue("More from Ada Star" in titles)
        val actorRow = result.personalizedRows
            .first { it.first == "More from Ada Star" }
        assertTrue(actorRow.second.size >= 4)
        assertTrue(actorRow.second.all {
            it.reason == "More from Ada Star"
        })
        // No title appears in two personalized rows.
        val keys = result.personalizedRows.flatMap { row ->
            row.second.map { "${it.item.type}_${it.item.id}" }
        }
        assertEquals(keys.size, keys.distinct().size)
    }

    @Test
    fun homeDiscoveryPersonRowsWithoutSeeds() {
        val pool = (1..6).map {
            item("$it", "Solo Film $it", cast = "Ada Star")
        }
        val result = Discovery.homeDiscovery(
            positiveSeeds = emptyList(),
            pool = pool,
            actorNames = listOf("Ada Star"),
        )
        assertTrue(result.recommendations.isEmpty())
        assertEquals(
            listOf("More from Ada Star"),
            result.personalizedRows.map { it.first },
        )
    }

    @Test
    fun homeDiscoveryCacheIsSingleEntryExactKey() {
        HomeDiscoveryCache.clear()
        val value = Discovery.HomeDiscovery()
        HomeDiscoveryCache.put("k1", value)
        assertSame(value, HomeDiscoveryCache.get("k1"))
        assertNull(HomeDiscoveryCache.get("k2"))
        HomeDiscoveryCache.put("k2", value)
        assertNull(HomeDiscoveryCache.get("k1"))
        HomeDiscoveryCache.clear()
        assertNull(HomeDiscoveryCache.get("k2"))
    }

    @Test
    fun posterPrewarmIsBrowseOrderBoundedDistinct() {
        // Batch 6/6: prefetch selects ITEMS in browse order
        // (exact ArtImage request per item+slot), not provider
        // icon URLs under a url key no card requests anymore.
        val items = listOf(
            item("1", "A", icon = "https://x/a.jpg"),
            item("2", "B", icon = ""),
            item("1", "A copy", icon = "https://x/a.jpg"),
            item("4", "D", icon = "https://x/d.jpg"),
            item("5", "E", icon = "https://x/e.jpg"),
        )
        assertEquals(
            listOf("1", "2"),
            ArtPrefetch.firstScreenful(items, cap = 2)
                .map { it.id },
        )
        assertTrue(
            ArtPrefetch.firstScreenful(items, cap = 0).isEmpty(),
        )
        assertEquals(12, ArtPrefetch.MAX_PER_SECTION)
    }

    @Test
    fun rootSliceIgnoresUnrelatedUiState() {
        val base = UiState(ready = true, activeProfileId = "p1")
        val unrelated = base.copy(
            searchHistory = listOf("dune"),
            heroItems = listOf(item("9", "Hero")),
            spotlightTitle = "Spotlight",
        )
        assertTrue(base.toRootSlice().sameAs(unrelated.toRootSlice()))
        val relevant = base.copy(catalogUpdating = true)
        assertFalse(base.toRootSlice().sameAs(relevant.toRootSlice()))
    }

    @Test
    fun browseResultCacheCapsAndProtectsDefaults() {
        BrowseResultCache.clear()
        val catalog = Any()
        fun result() = Discovery.BrowseResult(emptyList())
        BrowseResultCache.put(
            "default-vod", catalog, result(),
            categoryCounts = mapOf("1" to 10),
        )
        repeat(BrowseResultCache.MAX_ENTRIES + 6) { index ->
            BrowseResultCache.put("filter-$index", catalog, result())
        }
        // Default survives; oldest filters evicted; cap held.
        assertTrue(
            BrowseResultCache.get("default-vod", catalog) != null,
        )
        assertNull(BrowseResultCache.get("filter-0", catalog))
        val retained = (0 until BrowseResultCache.MAX_ENTRIES + 6)
            .count {
                BrowseResultCache.get("filter-$it", catalog) != null
            }
        assertTrue(retained < BrowseResultCache.MAX_ENTRIES)
        BrowseResultCache.clear()
    }

    @Test
    fun browseWindowExpansionBudget() {
        // Comfortably ahead: no expansion.
        assertFalse(
            BrowseWindow.shouldExpand(1_000, 0, 10, 240, 5_000),
        )
        // Near end but inside the coalesce interval: wait.
        assertFalse(
            BrowseWindow.shouldExpand(1_050, 1_000, 200, 240, 5_000),
        )
        // Near end after the interval: expand.
        assertTrue(
            BrowseWindow.shouldExpand(1_200, 1_000, 200, 240, 5_000),
        )
        // Urgent margin: immediate even inside the interval,
        // so the grid never hits a blank end.
        assertTrue(
            BrowseWindow.shouldExpand(1_010, 1_000, 230, 240, 5_000),
        )
        // Nothing left to expand into.
        assertFalse(
            BrowseWindow.shouldExpand(9_999, 0, 239, 240, 240),
        )
        assertEquals(390, BrowseWindow.expandedCount(240, 5_000))
        assertEquals(300, BrowseWindow.expandedCount(240, 300))
    }

    @Test
    fun browseResultCachePinnedItemsBudget() {
        BrowseResultCache.clear()
        val catalog = Any()
        fun bigResult(count: Int) = Discovery.BrowseResult(
            (1..count).map { item("i$it", "T$it") },
        )
        BrowseResultCache.put(
            "default-vod", catalog, bigResult(60_000),
            categoryCounts = mapOf("1" to 10),
        )
        BrowseResultCache.put("filter-a", catalog, bigResult(60_000))
        BrowseResultCache.put("filter-b", catalog, bigResult(60_000))
        // 180k > 160k budget: oldest filter evicted, default
        // and newest kept.
        assertTrue(
            BrowseResultCache.get("default-vod", catalog) != null,
        )
        assertNull(BrowseResultCache.get("filter-a", catalog))
        assertTrue(
            BrowseResultCache.get("filter-b", catalog) != null,
        )
        BrowseResultCache.clear()
    }

    /**
     * Frame/Baseline gate (audit B P1): generated profiles
     * must not bloat past their audited size (+10% headroom).
     * Trimming itself needs a GT 6 macrobenchmark run; this
     * gate stops silent growth until then. Skips when the
     * generated files are absent (source-only checkout).
     */
    @Test
    fun baselineProfilesDoNotBloat() {
        val candidates = listOf(
            java.io.File(
                "src/main/generated/baselineProfiles/" +
                    "baseline-prof.txt",
            ),
            java.io.File(
                "app/src/main/generated/baselineProfiles/" +
                    "baseline-prof.txt",
            ),
        )
        val baseline = candidates.firstOrNull { it.isFile }
            ?: return
        val startup = java.io.File(
            baseline.parentFile, "startup-prof.txt",
        )
        fun lines(file: java.io.File): Int =
            file.bufferedReader().useLines { it.count() }
        assertTrue(
            "baseline-prof.txt bloated: ${lines(baseline)} lines",
            lines(baseline) <= 77_000,
        )
        if (startup.isFile) {
            assertTrue(
                "startup-prof.txt bloated: ${lines(startup)} lines",
                lines(startup) <= 67_500,
            )
        }
    }

    @Test
    fun browseScrollStatesCapKeepsCurrent() {
        val state = BrowseUiState(SortMode.RECENT)
        val first = state.scrollFor("k0")
        repeat(BrowseUiState.MAX_SCROLL_STATES + 4) { index ->
            state.scrollFor("k${index + 1}")
        }
        val current = state.scrollFor("current")
        assertSame(current, state.scrollFor("current"))
        assertTrue(
            state.scrollByFilterSnapshot().size <=
                BrowseUiState.MAX_SCROLL_STATES,
        )
        // Eldest was evicted: a fresh state, not the original.
        assertFalse(state.scrollFor("k0") === first)
    }
}

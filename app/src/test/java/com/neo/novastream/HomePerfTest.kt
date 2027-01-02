package com.neo.novastream

import com.neo.novastream.ui.HomeDiscoveryRouting
import com.neo.novastream.ui.cardPanelBelowPoster
import com.neo.novastream.ui.cardPanelGradientStartY
import com.neo.novastream.ui.TraceHomePerf

import com.neo.novastream.data.PerformanceEngine

import com.neo.novastream.data.Catalog
import com.neo.novastream.data.Category
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.HomeSnapshot
import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TmdbRatings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression test for the v1.2.4 "Home takes so long to load" hang:
 * Home derivation over Mohammed's real catalog scale
 * (11,395 live / 32,581 movies / 15,925 series) must be a bounded
 * single pass, not full sorts + per-comparison title normalization.
 */
class HomePerfTest {

    private fun syntheticCatalog(): Catalog {
        val live = (1..11_395).map {
            StreamItem(
                id = it.toString(), name = "Channel $it FHD",
                type = ContentType.LIVE, categoryId = "${it % 40}",
            )
        }
        val vod = (1..32_581).map {
            StreamItem(
                id = it.toString(),
                name = "Movie Number $it 4K ${1990 + it % 35}",
                type = ContentType.VOD,
                categoryId = "${it % 60}",
                rating = (it % 95) / 10.0, // <9.5: plausible (v1.2.118 low-vote guard)
                added = 1_700_000_000L + it,
                cast = "Actor ${it % 5000}, Actress ${it % 7000}",
            )
        }
        val series = (1..15_925).map {
            StreamItem(
                id = it.toString(),
                name = "Series Number $it ${2000 + it % 25}",
                type = ContentType.SERIES,
                categoryId = "${it % 30}",
                rating = (it % 97) / 10.0,
                added = 1_700_000_000L + it * 2L,
                cast = "Actor ${it % 5000}",
            )
        }
        return Catalog(
            liveCategories = (0 until 40).map { Category("$it", "Live $it", ContentType.LIVE) },
            vodCategories = (0 until 60).map { Category("$it", "Movies $it", ContentType.VOD) },
            seriesCategories = (0 until 30).map { Category("$it", "Series $it", ContentType.SERIES) },
            live = live, vod = vod, series = series,
            fetchedAt = 1_700_000_000_000L,
        )
    }

    @Test
    fun `home derivation over 60k catalog is bounded and correct`() {
        val catalog = syntheticCatalog()
        // Known TMDB ratings for a slice (server rating never used).
        val tmdbCache = catalog.vod.take(2_000).associate {
            TmdbRatings.cacheKey(it) to it.rating.toString()
        }
        val startNs = System.nanoTime()
        val home = CatalogQuery.homeDerived(
            catalog, hideAdult = false, dayOfYear = 342, tmdbCache = tmdbCache,
        )
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000
        println("homeDerived 60k: ${elapsedMs}ms")
        // Generous CI bound; the old path (full sorts whose comparator
        // rebuilt IMDb/title keys per comparison + regex compiles in
        // titleKey) took orders of magnitude longer on device.
        assertTrue("homeDerived took ${elapsedMs}ms", elapsedMs < 3_000)

        assertEquals(Triple(11_395, 32_581, 15_925), home.visibleCounts)
        assertEquals(5, home.heroItems.size)
        assertEquals(20, home.recentlyAdded.size)
        assertEquals(20, home.topRated.size)
        // Recently added is newest-first (series added = base + 2*id wins).
        val added = home.recentlyAdded.map { it.added }
        assertEquals(added.sortedDescending(), added)
        // Top rated is rating-descending, best possible is 9.4.
        val ratings = home.topRated.map {
            tmdbCache[TmdbRatings.cacheKey(it)]?.toDouble() ?: 0.0
        }
        assertEquals(ratings.sortedDescending(), ratings)
        assertEquals(9.4, ratings.first(), 0.001)
        assertTrue(home.spotlightTitle.isNotBlank())
        assertEquals(20, home.spotlightItems.size)
    }

    @Test
    fun `bounded recentlyAdded and topRated match full-sort order`() {
        val catalog = syntheticCatalog()
        val recent = CatalogQuery.recentlyAdded(catalog, false, limit = 20)
        val expectedRecent = (catalog.vod + catalog.series)
            .filter { it.added > 0 }
            .sortedByDescending { it.added }
            .take(20)
        assertEquals(expectedRecent.map { it.id to it.type }, recent.map { it.id to it.type })

        val tmdbCache = catalog.vod.take(2_000).associate {
            TmdbRatings.cacheKey(it) to it.rating.toString()
        }
        val top = CatalogQuery.topRated(catalog, false, limit = 20, tmdbCache = tmdbCache)
        assertEquals(20, top.size)
        assertEquals(
            9.4,
            tmdbCache[TmdbRatings.cacheKey(top.first())]?.toDouble() ?: 0.0,
            0.001,
        )
    }

    @Test
    fun `titleKey is stable and cached for repeated names`() {
        val name = "Captain America: The First Avenger 4K 2011"
        val first = CatalogQuery.titleKey(name)
        assertEquals("captain america first avenger", first)
        val startNs = System.nanoTime()
        repeat(50_000) { CatalogQuery.titleKey(name) }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000
        println("titleKey cached x50k: ${elapsedMs}ms")
        assertTrue("cached titleKey took ${elapsedMs}ms", elapsedMs < 1_000)
    }

    @Test
    fun `home snapshot round-trips through json`() {
        val snapshot = HomeSnapshot(
            profileId = "p1",
            catalogFetchedAt = 123L,
            hideAdult = false,
            hero = listOf(
                StreamItem(id = "1", name = "Hero", type = ContentType.VOD),
            ),
            counts = listOf(11_395, 32_581, 15_925),
            spotlightTitle = "Movies 3",
        )
        val raw = JsonUtil.json.encodeToString(HomeSnapshot.serializer(), snapshot)
        val decoded = JsonUtil.json.decodeFromString(HomeSnapshot.serializer(), raw)
        assertEquals(snapshot, decoded)
    }

    @Test
    fun `old home snapshot json defaults featured fields`() {
        // v1.2.8 snapshot JSON has no featuredDay/heroIsFeatured:
        // it must decode as a non-Featured hero (never flashes).
        val raw = """{"profileId":"p1","catalogFetchedAt":5,""" +
            """"hero":[],"recentlyAdded":[],"topRated":[],""" +
            """"spotlight":[],"counts":[1,2,3]}"""
        val decoded = JsonUtil.json.decodeFromString(
            HomeSnapshot.serializer(), raw,
        )
        assertEquals(false, decoded.heroIsFeatured)
        assertEquals(-1, decoded.featuredDay)
    }

    @Test
    fun homeDiscoveryRunsOnDiscoveryLaneNeverUrgent() {
        // Engine routing: persisted rows paint first, so the
        // fresh compute is background DISCOVERY work that
        // defers behind scroll/player; even with nothing
        // painted yet it must not claim the URGENT lane.
        assertEquals(
            PerformanceEngine.Lane.DISCOVERY,
            HomeDiscoveryRouting.lane(hasPaintedRows = true),
        )
        assertEquals(
            PerformanceEngine.Lane.DISCOVERY,
            HomeDiscoveryRouting.lane(hasPaintedRows = false),
        )
    }


    @Test
    fun traceEntryGhostsDeferAndCardPanelSkipsPosterOverdraw() {
        // Trace v1.2.407: Home entry 149+153ms frames
        // (three Featured pages one frame), steady scroll
        // issue+gpu 5+5ms (panel gradient filled under
        // opaque posters). Ghosts compose after 2 frames;
        // panel paints below poster only, gradient mapping
        // exact (startY = -1.5 x card width for 2:3 slot).
        assertEquals(0, TraceHomePerf.featuredGhostPageCount(0))
        assertEquals(0, TraceHomePerf.featuredGhostPageCount(1))
        assertEquals(1, TraceHomePerf.featuredGhostPageCount(2))
        assertEquals(1, TraceHomePerf.featuredGhostPageCount(9))
        assertTrue(
            cardPanelBelowPoster(
                hasPanelColors = true,
                isLive = false,
                naturalAspect = false,
            ),
        )
        assertEquals(
            false,
            cardPanelBelowPoster(
                hasPanelColors = true,
                isLive = true,
                naturalAspect = false,
            ),
        )
        assertEquals(
            false,
            cardPanelBelowPoster(
                hasPanelColors = false,
                isLive = false,
                naturalAspect = false,
            ),
        )
        assertEquals(
            -450f,
            cardPanelGradientStartY(300f),
            0.001f,
        )
    }

    @Test
    fun trace408BrowsePanelAndHomeEntrySpread() {
        // Trace v1.2.408: Browse cards pass
        // naturalAspect=true + useArtRecord=true
        // (reserved 2:3 slot), so the panel fix must
        // apply there; natural-aspect without a
        // reserved slot must not. Home entry rows
        // defer 2 frames at top only.
        assertTrue(
            cardPanelBelowPoster(
                hasPanelColors = true,
                isLive = false,
                naturalAspect = true,
                useArtRecord = true,
            ),
        )
        assertEquals(
            false,
            cardPanelBelowPoster(
                hasPanelColors = true,
                isLive = false,
                naturalAspect = true,
                useArtRecord = false,
            ),
        )
        assertEquals(
            false,
            TraceHomePerf.homeEntryRowsReady(0, atTop = true),
        )
        assertEquals(
            false,
            TraceHomePerf.homeEntryRowsReady(1, atTop = true),
        )
        assertTrue(
            TraceHomePerf.homeEntryRowsReady(2, atTop = true),
        )
        assertTrue(
            TraceHomePerf.homeEntryRowsReady(0, atTop = false),
        )
    }

    @Test
    fun trace409KeepHomeComposedAcrossSections() {
        // Trace v1.2.409: Home entry hit twice on return
        // from Settings because the tab switch disposed
        // Home. Plain section switches keep it composed
        // (hidden alpha-0 layer); actor/detail/overlay
        // still dispose it; glow clock only while
        // Featured is the visible surface.
        assertTrue(
            TraceHomePerf.keepHomeComposed(
                hasActor = false,
                hasDetail = false,
                hasOverlay = false,
            ),
        )
        assertEquals(
            false,
            TraceHomePerf.keepHomeComposed(
                hasActor = true,
                hasDetail = false,
                hasOverlay = false,
            ),
        )
        assertEquals(
            false,
            TraceHomePerf.keepHomeComposed(
                hasActor = false,
                hasDetail = true,
                hasOverlay = false,
            ),
        )
        assertEquals(
            false,
            TraceHomePerf.keepHomeComposed(
                hasActor = false,
                hasDetail = false,
                hasOverlay = true,
            ),
        )
        assertTrue(
            TraceHomePerf.homeVisible(
                sectionName = "HOME",
                hasActor = false,
                hasDetail = false,
                hasOverlay = false,
            ),
        )
        assertEquals(
            false,
            TraceHomePerf.homeVisible(
                sectionName = "SETTINGS",
                hasActor = false,
                hasDetail = false,
                hasOverlay = false,
            ),
        )
        assertEquals(
            false,
            TraceHomePerf.homeVisible(
                sectionName = "HOME",
                hasActor = false,
                hasDetail = true,
                hasOverlay = false,
            ),
        )
        assertTrue(TraceHomePerf.glowClockRuns(true))
        assertEquals(false, TraceHomePerf.glowClockRuns(false))
    }

}

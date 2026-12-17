package com.neo.novastream

import com.neo.novastream.data.ContentType
import com.neo.novastream.data.ImdbRatings
import com.neo.novastream.data.PosterLoads
import com.neo.novastream.data.RatingPrefetch
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TmdbRatings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.2.122: ratings prefetched ahead of the scroll position so
 * poster chips are instant instead of loading on the poster.
 */
class RatingPrefetchTest {

    private fun item(
        name: String,
        type: ContentType = ContentType.VOD,
        added: Long = 0L,
    ) = StreamItem(
        id = name.hashCode().toString(),
        name = name,
        type = type,
        added = added,
    )

    @Test
    fun `plan puts home priority first then most recent merged`() {
        val plan = RatingPrefetch.plan(
            priority = listOf(item("Home Pick 2024")),
            vod = listOf(
                item("Old Movie 2020", added = 100),
                item("New Movie 2026", added = 300),
            ),
            series = listOf(
                item("Mid Show 2025", ContentType.SERIES, added = 200),
            ),
            needs = { true },
        )
        assertEquals(
            listOf("Home Pick 2024", "New Movie 2026", "Mid Show 2025", "Old Movie 2020"),
            plan.map { it.name },
        )
    }

    @Test
    fun `plan dedupes copies of one title and respects cap`() {
        val plan = RatingPrefetch.plan(
            priority = emptyList(),
            vod = listOf(
                item("Dune 2021", added = 50),
                item("Dune 4K 2021", added = 49),
                item("Dune FHD 2021", added = 48),
                item("Arrival 2016", added = 47),
                item("Tenet 2020", added = 46),
            ),
            series = emptyList(),
            cap = 2,
            needs = { true },
        )
        // 4K/FHD copies share Dune's rating cache key: one fetch.
        assertEquals(2, plan.size)
        assertEquals("Dune 2021", plan[0].name)
        assertEquals("Arrival 2016", plan[1].name)
    }

    @Test
    fun `plan skips known titles live and invisible tail`() {
        val known = item("Known 2024", added = 90)
        val plan = RatingPrefetch.plan(
            priority = emptyList(),
            vod = listOf(
                known,
                item("Channel", ContentType.LIVE, added = 99),
                item("Hidden 2024", added = 98),
                item("Fresh 2026", added = 97),
            ),
            series = emptyList(),
            visible = { it.name != "Hidden 2024" },
            needs = { it.name != "Known 2024" },
        )
        assertEquals(listOf("Fresh 2026"), plan.map { it.name })
    }

    @Test
    fun `needsWork false once a chip exists either source`() {
        val imdbKnown = item("Prefetch Imdb Known 2024")
        ImdbRatings.resolved[ImdbRatings.cacheKey(imdbKnown)] =
            "8.1|tt1234567|Drama"
        assertFalse(RatingPrefetch.needsWork(imdbKnown))
        assertFalse(ImdbRatings.needsResolve(imdbKnown))

        val tmdbKnown = item("Prefetch Tmdb Known 2024")
        TmdbRatings.resolved[TmdbRatings.cacheKey(tmdbKnown)] = "7.4|Comedy"
        assertFalse(RatingPrefetch.needsWork(tmdbKnown))

        val unknown = item("Prefetch Unknown 2026")
        assertTrue(RatingPrefetch.needsWork(unknown))
        assertTrue(ImdbRatings.needsResolve(unknown))
        assertTrue(TmdbRatings.needsResolve(unknown))

        // Fresh miss: no chip, but no refetch for 30 days either.
        val miss = item("Prefetch Miss 2026")
        val today = System.currentTimeMillis() / 86_400_000L
        ImdbRatings.resolved[ImdbRatings.cacheKey(miss)] = "!$today"
        TmdbRatings.resolved[TmdbRatings.cacheKey(miss)] = "!$today"
        assertFalse(RatingPrefetch.needsWork(miss))
    }

    @Test
    fun `prefetch yields while posters load and during quiet window`() {
        // v1.2.123: poster loading slowed under prefetch, so
        // background rating work waits for posters + quiet window.
        val now = 100_000L
        assertTrue(PosterLoads.shouldYield(now, pendingCount = 3, lastActivity = 0L))
        assertTrue(
            PosterLoads.shouldYield(
                now, pendingCount = 0,
                lastActivity = now - PosterLoads.QUIET_MS + 1,
            ),
        )
        assertFalse(
            PosterLoads.shouldYield(
                now, pendingCount = 0,
                lastActivity = now - PosterLoads.QUIET_MS,
            ),
        )
        // Tracker count floors at zero on stray finishes.
        PosterLoads.onFinish()
        assertTrue(PosterLoads.pending.get() >= 0)
        PosterLoads.onStart()
        assertTrue(PosterLoads.shouldYieldNow())
        PosterLoads.onFinish()
    }
}

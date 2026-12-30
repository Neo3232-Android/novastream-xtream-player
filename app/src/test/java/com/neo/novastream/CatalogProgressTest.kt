package com.neo.novastream

import com.neo.novastream.data.CatalogProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogProgressTest {

    @Test
    fun `wire bytes over content length is exact capped 99`() {
        assertEquals(0, CatalogProgress.percent(0, 1000, 0))
        assertEquals(50, CatalogProgress.percent(500, 1000, 0))
        assertEquals(99, CatalogProgress.percent(1000, 1000, 0))
        // Header total wins over previous total.
        assertEquals(25, CatalogProgress.percent(250, 1000, 500))
    }

    @Test
    fun `chunked uses previous exact wire total only`() {
        assertEquals(25, CatalogProgress.percent(250, -1, 1000))
        assertEquals(99, CatalogProgress.percent(5000, -1, 1000))
        // No header and no previous total: unknown, not guessed.
        assertEquals(0, CatalogProgress.percent(5000, -1, 0))
    }

    @Test
    fun `overall is received wire bytes over total wire bytes`() {
        val plan = CatalogProgress.BytePlan(
            mapOf(
                "liveCats" to 100L, "live" to 900L,
                "vodCats" to 100L, "vod" to 2900L,
                "seriesCats" to 100L, "series" to 1900L,
            )
        )
        // Live categories+streams fully downloaded: 1000/6000.
        plan.update("liveCats", 100, 100)
        plan.complete("liveCats", 100)
        plan.update("live", 900, 900)
        val liveDone = plan.complete("live", 900)
        assertEquals(16, liveDone)
        assertEquals(100, plan.sectionPercent("live"))
        // Half of Movies streams: (1000+1500)/6000 = 41.
        plan.update("vodCats", 100, 100)
        plan.complete("vodCats", 100)
        val moviesHalf = plan.update("vod", 1400, 2900)
        assertEquals(41, moviesHalf)
        assertEquals(50, plan.sectionPercent("vod"))
        assertEquals(0, plan.sectionPercent("series"))
    }

    @Test
    fun `series percent tracks its own bytes exactly`() {
        val plan = CatalogProgress.BytePlan(emptyMap())
        // Header totals arrive with each response.
        plan.update("seriesCats", 50, 100)
        assertEquals(50, plan.sectionPercent("series"))
        plan.complete("seriesCats", 100)
        plan.update("series", 475, 1900)
        // (100 + 475) / (100 + 1900) = 28 (floor).
        assertEquals(28, plan.sectionPercent("series"))
        plan.update("series", 1900, 1900)
        assertEquals(99, plan.sectionPercent("series"))
        plan.complete("series", 1900)
        assertEquals(100, plan.sectionPercent("series"))
    }

    @Test
    fun `overall monotonic and 100 only after verification`() {
        val plan = CatalogProgress.BytePlan(
            mapOf("live" to 100L, "vod" to 100L, "series" to 100L)
        )
        val high = plan.update("vod", 99, 100)
        assertEquals(high, plan.update("vod", 10, 100))
        plan.complete("live", 100)
        plan.complete("vod", 100)
        plan.complete("series", 100)
        assertEquals(99, plan.percent())
        assertEquals(100, plan.verified())
        assertTrue(plan.percent() == 100)
    }

    @Test
    fun `actual total replaces previous total`() {
        val plan = CatalogProgress.BytePlan(
            mapOf("seriesCats" to 100L, "series" to 1000L)
        )
        // Catalog grew: header says 2000, percent uses 2000.
        plan.update("series", 1000, 2000)
        assertEquals(47, plan.sectionPercent("series"))
    }
}

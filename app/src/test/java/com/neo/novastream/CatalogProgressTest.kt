package com.neo.novastream

import com.neo.novastream.data.CatalogProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogProgressTest {

    @Test
    fun `content length gives exact percent capped at 99`() {
        assertEquals(0, CatalogProgress.percent(0, 1000, 0))
        assertEquals(50, CatalogProgress.percent(500, 1000, 0))
        assertEquals(99, CatalogProgress.percent(1000, 1000, 0))
    }

    @Test
    fun `missing length uses persisted estimate`() {
        assertEquals(25, CatalogProgress.percent(250, -1, 1000))
        assertEquals(99, CatalogProgress.percent(5000, -1, 1000))
    }

    @Test
    fun `received past compressed length falls back to estimate`() {
        // Gzipped body: counter sees decompressed bytes > Content-Length.
        assertEquals(60, CatalogProgress.percent(1200, 800, 2000))
    }

    @Test
    fun `overall weights payloads and caps before verification`() {
        val plan = CatalogProgress.WorkPlan(
            mapOf(
                "live" to 1_000_000L,
                "vod" to 32_000_000L,
                "series" to 20_000_000L,
            )
        )
        plan.complete("account")
        val liveOnly = plan.complete("live")
        // Tiny Live payload is not one third of the refresh.
        assertTrue(liveOnly in 5..12)
        listOf(
            "liveCats", "vodCats", "seriesCats", "vod", "series",
            "enrichVod", "enrichSeries", "publish",
            "prepareVod", "prepareSeries",
        ).forEach { plan.complete(it) }
        assertEquals(99, plan.percent())
        assertEquals(100, plan.verified())
    }

    @Test
    fun `overall is monotonic when estimates overshoot`() {
        val plan = CatalogProgress.WorkPlan(
            mapOf("live" to 10L, "vod" to 10L, "series" to 10L)
        )
        val high = plan.update("vod", 0.99)
        assertEquals(high, plan.update("vod", 0.10))
        assertTrue(plan.update("series", 0.50) >= high)
    }

    @Test
    fun `estimate prefers persisted then previous count then default`() {
        assertEquals(123L, CatalogProgress.estimate("series", 123, 999))
        assertEquals(12_000L, CatalogProgress.estimate("series", 0, 10))
        assertEquals(20L * 1024 * 1024, CatalogProgress.estimate("series", 0, 0))
    }

    @Test
    fun `sequential sections each own percent overall weighted`() {
        val plan = CatalogProgress.WorkPlan(
            mapOf(
                "live" to 6_000_000L,
                "vod" to 32_000_000L,
                "series" to 20_000_000L,
            )
        )
        plan.complete("account")
        plan.complete("liveCats")
        val liveDone = plan.complete("live")
        plan.complete("vodCats")
        val moviesHalf = plan.update("vod", 0.50)
        // Series has not started: overall reflects Live done +
        // half of Movies only, never Series work.
        assertTrue(moviesHalf > liveDone)
        assertTrue(moviesHalf < 60)
        plan.complete("vod")
        plan.complete("enrichVod")
        plan.complete("seriesCats")
        val seriesHalf = plan.update("series", 0.50)
        assertTrue(seriesHalf > moviesHalf)
        assertTrue(seriesHalf < 99)
    }
}

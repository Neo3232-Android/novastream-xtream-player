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
        // Categories alone must not show 50%: streams hold
        // the bulk of the section weight.
        assertTrue(plan.sectionPercent("series") < 10)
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
        plan.complete("liveCats", 100)
        plan.complete("live", 100)
        plan.complete("vodCats", 100)
        plan.complete("vod", 100)
        plan.complete("seriesCats", 100)
        plan.complete("series", 100)
        assertEquals(99, plan.percent())
        assertEquals(100, plan.verified())
        assertTrue(plan.percent() == 100)
    }

    // Mohammed screenshot v1.2.384: chunked response, no
    // Content-Length, no previous wire totals — finished
    // sections pinned Series + overall at 99% for the
    // whole download. Item counts vs the previous catalog
    // must climb gradually and hold the bar down.
    @Test
    fun `chunked unknown total climbs by item count never instant 99`() {
        val plan = CatalogProgress.BytePlan(
            CatalogProgress.Previous(
                itemCounts = mapOf(
                    "liveCats" to 100L, "live" to 11_026L,
                    "vodCats" to 100L, "vod" to 32_878L,
                    "seriesCats" to 100L, "series" to 16_074L,
                ),
            )
        )
        plan.complete("liveCats", 10_000)
        plan.complete("live", 2_000_000)
        plan.complete("vodCats", 10_000)
        plan.complete("vod", 6_000_000)
        plan.complete("seriesCats", 10_000)
        // Series streams just started: section and overall
        // must NOT be 99.
        plan.updateItems("series", 128)
        assertTrue(plan.sectionPercent("series") < 10)
        assertTrue(plan.percent() < 90)
        // Half the series parsed: section ~50, overall
        // climbs with it, monotonic.
        val before = plan.percent()
        plan.updateItems("series", 8_037)
        assertTrue(plan.sectionPercent("series") in 45..55)
        assertTrue(plan.percent() > before)
        assertTrue(plan.percent() < 99)
        // Near the previous count: high but not pinned 99
        // before the unit actually completes.
        plan.updateItems("series", 16_000)
        assertTrue(plan.sectionPercent("series") in 90..99)
        plan.complete("series", 3_000_000)
        assertEquals(100, plan.sectionPercent("series"))
        assertEquals(99, plan.percent())
        assertEquals(100, plan.verified())
    }

    @Test
    fun `categories done alone never makes section 99`() {
        val plan = CatalogProgress.BytePlan(
            CatalogProgress.Previous(
                itemCounts = mapOf(
                    "seriesCats" to 100L, "series" to 16_074L,
                ),
                decompressedTotals = mapOf(
                    "seriesCats" to 20_000L,
                    "series" to 8_000_000L,
                ),
            )
        )
        plan.complete("seriesCats", 5_000)
        assertTrue(plan.sectionPercent("series") < 5)
        // Decompressed bytes climb the section gradually.
        plan.updateDecompressed("series", 4_000_000)
        assertTrue(plan.sectionPercent("series") in 45..55)
    }

    @Test
    fun `grown catalog corrects instead of pinning 99 early`() {
        val plan = CatalogProgress.BytePlan(
            CatalogProgress.Previous(
                itemCounts = mapOf("series" to 10_000L),
            )
        )
        plan.updateItems("series", 10_000)
        val atPrevious = plan.sectionPercent("series")
        // Catalog grew 20%: percent keeps climbing past the
        // previous total instead of sitting at 99.
        plan.updateItems("series", 12_000)
        assertTrue(plan.sectionPercent("series") >= atPrevious)
        assertTrue(plan.sectionPercent("series") <= 99)
        assertTrue(
            CatalogProgress.correctedFraction(10_500, 10_000) < 1.0,
        )
        assertTrue(
            CatalogProgress.correctedFraction(12_000, 10_000) >
                CatalogProgress.correctedFraction(10_500, 10_000),
        )
    }

    // Phase 7: first-ever load has no denominator, so no
    // invented percent (was items/(items+5000)). Unknown
    // until a header total, completion, or verification;
    // normal refresh (previous signals) is unchanged.
    @Test
    fun `first load unknown total is indeterminate not invented`() {
        val plan = CatalogProgress.BytePlan(emptyMap())
        assertTrue(!plan.hasPrevious)
        assertTrue(!plan.overallKnown())
        assertTrue(!plan.sectionKnown("live"))
        plan.complete("liveCats", 5_000)
        plan.updateItems("live", 1_000)
        plan.updateItems("live", 11_000)
        plan.update("live", 2_000_000, -1)
        // Items/bytes moving, total unknown: still unknown,
        // percent stays 0 internally and must not display.
        assertTrue(!plan.sectionKnown("live"))
        assertTrue(!plan.overallKnown())
        assertEquals(0, plan.sectionPercent("live"))
        assertEquals(0, plan.percent())
        // Header total makes this section exact, overall
        // stays unknown (other sections unsized).
        plan.update("live", 2_000_000, 4_000_000)
        assertTrue(plan.sectionKnown("live"))
        assertTrue(plan.sectionPercent("live") in 40..60)
        assertTrue(!plan.overallKnown())
        // Completion + verification are exact endpoints.
        plan.complete("live", 4_000_000)
        assertEquals(100, plan.sectionPercent("live"))
        assertTrue(!plan.overallKnown())
        assertEquals(100, plan.verified())
        assertTrue(plan.overallKnown())
    }

    // Mohammed v1.2.389: Live+Movies done showed overall
    // 50% and Series was the remaining 50%, although the
    // catalog is 11,026 live / 32,878 movies / 16,074
    // series. Overall must follow item share (~73% after
    // Live+Movies), even when Series bytes are heavy.
    @Test
    fun `overall follows catalog item share not series byte weight`() {
        val plan = CatalogProgress.BytePlan(
            CatalogProgress.Previous(
                // Series wire weight equals Live+Movies
                // combined: byte weighting would show 50%.
                wireTotals = mapOf(
                    "liveCats" to 10_000L, "live" to 1_000_000L,
                    "vodCats" to 10_000L, "vod" to 2_000_000L,
                    "seriesCats" to 10_000L,
                    "series" to 3_020_000L,
                ),
                itemCounts = mapOf(
                    "liveCats" to 100L, "live" to 11_026L,
                    "vodCats" to 100L, "vod" to 32_878L,
                    "seriesCats" to 100L, "series" to 16_074L,
                ),
            )
        )
        plan.complete("liveCats", 10_000)
        plan.complete("live", 1_000_000)
        plan.complete("vodCats", 10_000)
        plan.complete("vod", 2_000_000)
        plan.complete("seriesCats", 10_000)
        assertTrue(plan.percent() in 70..74)
        // Half of Series items: overall climbs by half of
        // Series' ~27% share, not half the bar.
        plan.updateItems("series", 8_037)
        assertTrue(plan.percent() in 83..88)
        plan.complete("series", 3_020_000)
        assertEquals(99, plan.percent())
        assertEquals(100, plan.verified())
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

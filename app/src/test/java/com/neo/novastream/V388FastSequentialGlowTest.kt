package com.neo.novastream

import com.neo.novastream.data.CanonicalId
import com.neo.novastream.data.CatalogProgress
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.StreamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.2.388: fast sequential refresh + exact shader glow.
 * Mohammed: refresh was sequential, not all together, but
 * way faster; and the v1.2.387 baked-bitmap glow did not
 * look as good as the approved shader. History audit:
 * original pipeline was sequential downloads with enrich
 * after downloads; v1.2.383 moved Movies enrich between
 * Movies and Series, and the prepared gate computed
 * Movies then Series one by one on the refresh screen.
 */
class V388FastSequentialGlowTest {

    @Test
    fun `sequential sections percent honest overall`() {
        val plan = CatalogProgress.BytePlan(
            mapOf(
                "liveCats" to 100L, "live" to 900L,
                "vodCats" to 100L, "vod" to 2900L,
                "seriesCats" to 100L, "series" to 1900L,
            )
        )
        // Live finishes first; Movies/Series still waiting
        // at 0 and overall reflects only Live's share.
        plan.complete("liveCats", 100)
        plan.complete("live", 900)
        assertEquals(100, plan.sectionPercent("live"))
        assertEquals(0, plan.sectionPercent("vod"))
        assertEquals(0, plan.sectionPercent("series"))
        assertTrue(plan.percent() in 10..20)
        // Movies half: its own percent climbs, Series 0.
        plan.complete("vodCats", 100)
        plan.update("vod", 1450, 2900)
        assertTrue(plan.sectionPercent("vod") in 45..55)
        assertEquals(0, plan.sectionPercent("series"))
        assertTrue(CatalogProgress.isFutureSection("series", "vod"))
        assertTrue(CatalogProgress.isFutureSection("seriesCats", "enrichVod"))
        assertFalse(CatalogProgress.isFutureSection("vod", "vod"))
    }

    @Test
    fun `canonical enrich donor rules unchanged`() {
        fun item(id: String, name: String, cid: String) = StreamItem(
            id = id, name = name, type = ContentType.VOD,
            canonicalId = cid, releaseDate = "2024-01-01",
        )
        val donor = item("1", "Heat 2024 FHD", "imdb:tt1234567")
        val copy = item("2", "Heat 2024 4K", "")
        val selfOnly = item("3", "Solo 2024", "tmdb:movie:55")
        val out = CanonicalId.enrich(listOf(donor, copy, selfOnly))
        assertEquals("imdb:tt1234567", out[1].canonicalId)
        assertEquals("tmdb:movie:55", out[2].canonicalId)
        // Ambiguous donors never enrich.
        val a = item("4", "Dune 2024 FHD", "imdb:tt1111111")
        val b = item("5", "Dune 2024 HD", "imdb:tt2222222")
        val c = item("6", "Dune 2024 4K", "")
        assertEquals(
            "",
            CanonicalId.enrich(listOf(a, b, c))[2].canonicalId,
        )
    }

    @Test
    fun `canonical from fields lowercase and mixed case`() {
        assertEquals(
            "imdb:tt1234567",
            CanonicalId.fromFields(
                mapOf("imdb_id" to "tt1234567"), ContentType.VOD,
            ),
        )
        assertEquals(
            "tmdb:tv:1396",
            CanonicalId.fromFields(
                mapOf("TMDB_ID" to "1396"), ContentType.SERIES,
            ),
        )
        assertEquals(
            "",
            CanonicalId.fromFields(
                mapOf("genre" to "Drama"), ContentType.VOD,
            ),
        )
    }

    @Test
    fun `fast sequential refresh and exact shader glow wiring`() {
        val root = listOf(File("."), File(".."), File("../.."))
            .first { File(it, "data/src/main/java").exists() }
        val api = File(
            root,
            "data/src/main/java/com/neo/novastream/data/XtreamApi.kt",
        ).readText()
        // Sequential streams: Live, then Movies, then Series;
        // only tiny next categories prefetch, Movies enrich
        // overlaps the Series download.
        assertTrue(api.contains("Sequential provider fetch"))
        assertTrue(api.contains("vodCatsDeferred"))
        assertTrue(api.contains("seriesCatsDeferred"))
        assertTrue(api.contains("val vodDeferred = async(Dispatchers.Default)"))
        assertFalse(api.contains("vodRawDeferred"))
        assertFalse(api.contains("seriesRawDeferred"))
        assertTrue(api.contains("BufferedInputStream(counting, 128 * 1024)"))
        val vm = File(
            root,
            "app/src/main/java/com/neo/novastream/ui/AppViewModel.kt",
        ).readText()
        assertTrue(vm.contains("progressThrottled"))
        val ambient = File(
            root,
            "app/src/main/java/com/neo/novastream/ui/effects/AmbientEffect.kt",
        ).readText()
        // Exact approved shader is the GT 6 renderer; the
        // baked bitmap downgrade is gone.
        assertTrue(ambient.contains("drawAmbientShader("))
        assertTrue(ambient.contains("AmbientShaderCache"))
        assertFalse(ambient.contains("AmbientBitmapCache"))
        assertFalse(ambient.contains("bitmapWidth = 224"))
        val clock = File(
            root,
            "app/src/main/java/com/neo/novastream/ui/effects/EffectAnimation.kt",
        ).readText()
        assertTrue(clock.contains("48_000_000L"))
    }
}

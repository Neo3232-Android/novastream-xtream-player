package com.neo.novastream

import androidx.compose.ui.graphics.Color
import com.neo.novastream.data.CanonicalId
import com.neo.novastream.data.CatalogProgress
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.StreamItem
import com.neo.novastream.ui.effects.EffectPresets
import com.neo.novastream.ui.effects.ambientGlowCacheKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.2.387: refresh speed + GPU jank (Mohammed diagnostics
 * home_derived=1713ms, steady janky 270/554, dominant
 * issue=149 gpu=85; refresh screenshot Live done, Movies
 * 65%, overall 26%, Series waiting — very slow).
 */
class V387RefreshGpuTest {

    @Test
    fun `prefetched categories never steal sequential turn`() {
        assertTrue(CatalogProgress.isFutureSection("vodCats", "live"))
        assertTrue(CatalogProgress.isFutureSection("seriesCats", "vod"))
        assertTrue(CatalogProgress.isFutureSection("seriesCats", "enrichVod"))
        assertTrue(CatalogProgress.isFutureSection("vod", "live"))
        assertFalse(CatalogProgress.isFutureSection("liveCats", "account"))
        assertTrue(CatalogProgress.isFutureSection("series", "enrichVod"))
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
    fun `glow cache key separates colour size and rtl`() {
        val spec = EffectPresets.strongArtBleed(
            listOf(Color.Red, Color.Blue, Color.Red),
        )
        val base = ambientGlowCacheKey(spec, 340f, 300f, rtl = false)
        assertEquals(base, ambientGlowCacheKey(spec, 340.4f, 300.2f, false))
        assertNotEquals(base, ambientGlowCacheKey(spec, 300f, 300f, false))
        assertNotEquals(base, ambientGlowCacheKey(spec, 340f, 300f, true))
        val other = EffectPresets.strongArtBleed(
            listOf(Color.Green, Color.Blue, Color.Green),
        )
        assertNotEquals(base, ambientGlowCacheKey(other, 340f, 300f, false))
    }

    @Test
    fun `refresh overlap and cached glow wiring present`() {
        val root = listOf(File("."), File(".."), File("../.."))
            .first { File(it, "data/src/main/java").exists() }
        val api = File(
            root,
            "data/src/main/java/com/neo/novastream/data/XtreamApi.kt",
        ).readText()
        assertTrue(api.contains("vodCatsDeferred"))
        assertTrue(api.contains("seriesCatsDeferred"))
        assertTrue(api.contains("BufferedInputStream(counting, 128 * 1024)"))
        val ambient = File(
            root,
            "app/src/main/java/com/neo/novastream/ui/effects/AmbientEffect.kt",
        ).readText()
        assertTrue(ambient.contains("AmbientBitmapCache.get(glowKey)"))
        assertTrue(ambient.contains("bitmapWidth = 224"))
        assertTrue(ambient.contains("FilterQuality.Low"))
    }
}

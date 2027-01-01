package com.neo.novastream

import com.neo.novastream.data.PosterLoads
import com.neo.novastream.ui.tmdbSizeSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.2.317: Coil scale/precision mismatch re-decodes,
 * shared disk entry across sizes, glow clock during
 * scroll, ungated startup staged loads, prefetch cap race.
 */
class V317StutterTest {
    private fun src(path: String): String {
        for (root in listOf(File("."), File("app"), File(".."))) {
            val f = File(root, path)
            if (f.exists()) return f.readText()
        }
        error("missing $path")
    }

    @Test fun diskKeyCarriesFetchedSize() {
        assertEquals(
            "w342",
            tmdbSizeSegment(
                "https://image.tmdb.org/t/p/w342/abc.jpg",
            ),
        )
        assertEquals(
            "w1280",
            tmdbSizeSegment(
                "https://image.tmdb.org/t/p/w1280/abc.jpg",
            ),
        )
        assertEquals(
            "src",
            tmdbSizeSegment("https://provider.example/p.jpg"),
        )
    }

    @Test fun prefetchCapIsHardReservation() {
        val before = PosterLoads.prefetchPending.get()
        var reserved = 0
        while (PosterLoads.tryReservePrefetch()) reserved++
        assertEquals(
            PosterLoads.MAX_PREFETCH_IN_FLIGHT - before,
            reserved,
        )
        repeat(reserved) { PosterLoads.onPrefetchFinish() }
        assertEquals(before, PosterLoads.prefetchPending.get())
    }

    @Test fun explicitScalePrecisionAndGlowFreeze() {
        val poster = src(
            "ui/src/main/java/com/neo/novastream/ui/" +
                "ComponentsPoster.kt",
        )
        assertTrue(poster.contains("Precision.INEXACT"))
        assertTrue(poster.contains("Scale.FILL"))
        assertTrue(poster.contains("tmdbSizeSegment(decision.url)"))
        val glow = src(
            "app/src/main/java/com/neo/novastream/ui/effects/" +
                "EffectAnimation.kt",
        )
        assertTrue(glow.contains("ScrollGate.scrolling"))
        val vm = src(
            "app/src/main/java/com/neo/novastream/ui/" +
                "AppViewModel.kt",
        )
        // All 9 staged loads engine-gated after their timer (Phase 3).
        assertEquals(
            9,
            vm.split("PerformanceEngine.awaitAdmission")
                .size - 1,
        )
        assertFalse(poster.contains(".diskCacheKey(decision.pictureKey)"))
    }
}

package com.neo.novastream

import com.neo.novastream.data.ArtRecords
import com.neo.novastream.data.BackgroundWorkGate
import com.neo.novastream.data.PosterLoads
import com.neo.novastream.ui.FeaturedPageCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.2.316: Coil warm-cache root, prefetch pacing,
 * gate herd, art drain fairness, Featured exact,
 * minimize no-blank.
 */
class V316StutterRestoreTest {
    private fun src(path: String): String {
        for (root in listOf(File("."), File("app"), File(".."))) {
            val f = File(root, path)
            if (f.exists()) return f.readText()
        }
        error("missing $path")
    }

    @Test fun coilUsesRealDefaultDiskCacheDir() {
        val app = src(
            "app/src/main/java/com/neo/novastream/" +
                "NovaApplication.kt",
        )
        assertTrue(
            app.contains("resolve(\"coil3_disk_cache\")"),
        )
        // Both cold orphans cleaned once, marker-guarded.
        assertTrue(app.contains("coil_orphan_cleanup_v316"))
        assertTrue(app.contains("\"coil3_image_cache\""))
        assertTrue(app.contains("\"image_cache\""))
        val store = src(
            "data/src/main/java/com/neo/novastream/data/Store.kt",
        )
        assertTrue(store.contains("\"coil3_disk_cache\""))
        // Prefetch counted separately; dispatcher bounded.
        assertTrue(app.contains("onPrefetchStart()"))
        assertTrue(app.contains("maxRequests = 12"))
    }

    @Test fun prefetchCounterPacesAndGateWaits() {
        assertEquals(3, PosterLoads.MAX_PREFETCH_IN_FLIGHT)
        // v1.2.317: counted at enqueue (reservation),
        // onStart only refreshes activity.
        val before = PosterLoads.prefetchPending.get()
        assertTrue(PosterLoads.tryReservePrefetch())
        assertEquals(before + 1, PosterLoads.prefetchPending.get())
        PosterLoads.onPrefetchStart()
        assertEquals(before + 1, PosterLoads.prefetchPending.get())
        PosterLoads.onPrefetchFinish()
        assertEquals(before, PosterLoads.prefetchPending.get())
        // Gate must not release into a prefetch burst.
        assertFalse(
            BackgroundWorkGate.canRun(
                nowMs = 100_000L,
                scrollingNow = false,
                lastScrollActivityMs = 0L,
                posterPending = 0,
                lastPosterActivityMs = 0L,
                prefetchPending = 2,
            ),
        )
        assertTrue(
            BackgroundWorkGate.canRun(
                nowMs = 100_000L,
                scrollingNow = false,
                lastScrollActivityMs = 0L,
                posterPending = 0,
                lastPosterActivityMs = 0L,
                prefetchPending = 0,
            ),
        )
        val poster = src(
            "ui/src/main/java/com/neo/novastream/ui/" +
                "ComponentsPoster.kt",
        )
        assertTrue(poster.contains("tryReservePrefetch()"))
        assertTrue(poster.contains("delay(140)"))
    }

    @Test fun staggerClassesDistinctWithJitter() {
        // Same class, different seeds: spread, bounded.
        val a = BackgroundWorkGate.staggerFor(600L, 1L)
        val b = BackgroundWorkGate.staggerFor(600L, 200L)
        assertTrue(a in 600L..850L)
        assertTrue(b in 600L..850L)
        assertTrue(a != b)
        assertEquals(0L, BackgroundWorkGate.staggerFor(0L, 99L))
        val art = src(
            "data/src/main/java/com/neo/novastream/data/" +
                "ArtRecord.kt",
        )
        val rating = src(
            "data/src/main/java/com/neo/novastream/data/" +
                "RatingPrefetch.kt",
        )
        assertTrue(art.contains("staggerMs = 600L"))
        assertTrue(rating.contains("staggerMs = 1_400L"))
        assertFalse(art.contains("staggerMs = 900L"))
        assertFalse(rating.contains("staggerMs = 900L"))
        assertTrue(art.contains("pending.chunked(4)"))
    }

    @Test fun missingCapNeverStarvesSeries() {
        // 300 missing movies then 300 missing series, no
        // priority: series still gets its section share.
        val entries = (1..300).map { "vod$it" } +
            (1..300).map { "series$it" }
        val selected = ArtRecords.drainSelection(
            entries,
            sectionOf = { if (it.startsWith("vod")) 1 else 2 },
            kindOf = { 1 },
        )
        assertEquals(240, selected.size)
        assertTrue(selected.count { it.startsWith("series") } >= 60)
        assertTrue(selected.count { it.startsWith("vod") } >= 60)
        // Unused priority budget flows onward: total cap
        // still reached with only movies missing.
        val moviesOnly = ArtRecords.drainSelection(
            (1..400).map { "vod$it" },
            sectionOf = { 1 },
            kindOf = { 1 },
        )
        assertEquals(240, moviesOnly.size)
        // Refresh cap binds independently.
        val refresh = ArtRecords.drainSelection(
            (1..200).map { "r$it" },
            sectionOf = { 1 },
            kindOf = { 2 },
        )
        assertEquals(60, refresh.size)
    }

    @Test fun featuredCacheIsOwnerKeyed() {
        FeaturedPageCache.record("pA|vA", "VOD_7", 1501)
        FeaturedPageCache.record("pB|vB", "VOD_9", 1502)
        assertEquals(
            "VOD_7", FeaturedPageCache.identityFor("pA|vA"),
        )
        assertEquals(
            "VOD_9", FeaturedPageCache.identityFor("pB|vB"),
        )
        val page = FeaturedPageCache.restorePage(
            "pA|vA",
            listOf("VOD_1", "VOD_7", "VOD_9"),
            startPage = 1500,
            virtualCount = 3000,
        )
        assertEquals(1, Math.floorMod(page, 3))
        // Unknown owner starts fresh, never inherits.
        assertEquals(
            1500,
            FeaturedPageCache.restorePage(
                "pC|vC",
                listOf("VOD_1", "VOD_7"),
                startPage = 1500,
                virtualCount = 2000,
            ),
        )
    }

    @Test fun featuredRepublishAndLifecycleGuards() {
        val chrome = src(
            "app/src/main/java/com/neo/novastream/ui/" +
                "ScreensChrome.kt",
        )
        // Record suppressed until re-anchor for this list.
        assertTrue(chrome.contains("anchoredKey == itemsKey"))
        // Process-death saveable mirror.
        assertTrue(chrome.contains("rememberSaveable(ownerKey)"))
        // Auto-advance only while RESUMED.
        assertTrue(chrome.contains("active && resumed"))
        val home = src(
            "app/src/main/java/com/neo/novastream/ui/" +
                "HomeScreen.kt",
        )
        assertTrue(home.contains("ownerKey = state.activeProfileId"))
    }

    @Test fun minimizeLockAndDiffRetention() {
        val settings = src(
            "app/src/main/java/com/neo/novastream/ui/" +
                "AppViewModelSettings.kt",
        )
        val lock = settings
            .substringAfter("fun AppViewModel.lockAdult")
            .substringBefore("fun AppViewModel.clearCache")
        assertTrue(lock.contains("hiddenBefore"))
        assertTrue(
            lock.contains(
                "if (adultHiddenNow() == hiddenBefore) return",
            ),
        )
        val vm = src(
            "app/src/main/java/com/neo/novastream/ui/" +
                "AppViewModel.kt",
        )
        val refresh = vm
            .substringAfter("internal fun refreshDerived")
            .substringBefore("In-flight update download")
        // Diff retained filtered, never blanked.
        assertTrue(refresh.contains("state.catalogDiff.copy("))
        assertTrue(vm.contains("spotlightPair"))
    }
}

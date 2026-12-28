package com.neo.novastream

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Minimize/return transient blank Featured + jumpy posters
 * (Mohammed screenshot 2026-12-28): background adult re-lock
 * flipped hideAdult vs the persisted snapshot, the exact-match
 * cachedHero gate emptied Featured for ~1s, publish could blank
 * a painted hero/rows, and the skeleton slot was ~55dp taller
 * and wider than the real carousel card so rows shifted on swap.
 */
class RestoreFlash311Test {
    private fun src(path: String): String {
        val roots = listOf(File("."), File("app"), File(".."))
        for (root in roots) {
            val f = File(root, path)
            if (f.exists()) return f.readText()
        }
        error("missing $path")
    }

    @Test fun cachedHeroHasNoExactAdultMatchGate() {
        val featured = src(
            "data/src/main/java/com/neo/novastream/data/Featured.kt",
        )
        val cached = featured.substringAfter("fun cachedHero")
            .substringBefore("fun parseCatalog")
        assertFalse(cached.contains("snapshot.hideAdult == hideAdult"))
        assertFalse(cached.contains("snapshot.hiddenKey =="))
        assertTrue(cached.contains("Visibility.isVisible"))
    }

    @Test fun publishNeverBlanksPaintedHeroOrRows() {
        val vm = src(
            "app/src/main/java/com/neo/novastream/ui/AppViewModel.kt",
        )
        assertTrue(vm.contains("val keptHero"))
        assertTrue(vm.contains("heroItems = keptHero"))
        assertTrue(vm.contains("home.recentlyAdded\n                            .ifEmpty { it.recentlyAdded }"))
        assertFalse(vm.contains("smartCollections = if (partial) {\n                        emptyList()"))
    }

    @Test fun skeletonMatchesCarouselGeometry() {
        val home = src(
            "app/src/main/java/com/neo/novastream/ui/HomeScreen.kt",
        )
        val slot = home.substringAfter("Reserved Featured slot")
            .substringBefore("home_loading")
        assertTrue(slot.contains("FeaturedCardStyle.CLASSIC"))
        assertTrue(slot.contains("20.dp else 56.dp"))
        assertTrue(slot.contains("RoundedCornerShape(36.dp)"))
        assertFalse(slot.contains("162.dp"))
    }
}

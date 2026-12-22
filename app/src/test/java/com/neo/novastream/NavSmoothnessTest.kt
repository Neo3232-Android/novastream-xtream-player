package com.neo.novastream

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavSmoothnessTest {
    // Screens.kt was split (audit J): FloatingGlassNav lives
    // in ScreensChrome.kt, browse/home/search in their own
    // files. Guard the whole split package, not one file.
    private fun screens(): String {
        val candidates = listOf(
            File("app/src/main/java/com/neo/novastream/ui"),
            File("src/main/java/com/neo/novastream/ui"),
        )
        val dir = candidates.first { it.isDirectory }
        return dir.listFiles { f -> f.extension == "kt" }
            .orEmpty().sortedBy { it.name }
            .joinToString("\n") { it.readText() }
    }

    @Test
    fun navPillMorphIsLayoutPhaseNotContentSize() {
        val s = screens()
        val nav = s.substringAfter("\nfun FloatingGlassNav(")
            .substringBefore("fun GlassRail")
        assertFalse(nav.contains("animateContentSize"))
        assertTrue(nav.contains(".layout { measurable"))
        assertTrue(nav.contains("drawBehind"))
        assertTrue(nav.contains("key(s)"))
    }

    @Test
    fun tabSwitchSkipsWholeScreenEntranceAndCountsAreCached() {
        val s = screens()
        assertTrue(s.contains("Tab switch: no whole-screen"))
        assertTrue(s.contains("uiState.categoryCountsKey == countsKey"))
        // v1.2.216: every entering card bounces once. No
        // time guard (it suppressed scroll entries remounted
        // within its window); the fallback->paging swap
        // cannot replay because both sources feed ONE
        // items() call with identical keys.
        assertFalse(s.contains("EntranceOnceGuard"))
        assertTrue(s.contains("ONE items() for both sources"))
        assertFalse(s.contains("uiState.visited"))
        assertFalse(s.contains("animateCardEntrance"))
        assertTrue(s.contains("BackgroundWorkGate.onTransition()"))
    }
}

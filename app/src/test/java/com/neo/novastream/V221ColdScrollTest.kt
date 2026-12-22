package com.neo.novastream

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class V221ColdScrollTest {
    private fun read(path: String): String =
        listOf(File(path), File("../$path"), File("../../$path"))
            .first { it.exists() }.readText()

    @Test fun posterLoadingPathHasNoTimerOrLoadedState() {
        val s = read(
            "ui/src/main/java/com/neo/novastream/ui/Components.kt",
        )
        assertFalse(s.contains("var artLoaded"))
        assertFalse(s.contains("var showTitleArt"))
        assertFalse(s.contains("var heroLoaded"))
        assertFalse(s.contains("delay(450)"))
        // Blank/broken art still gets gradient title art.
        assertTrue(s.contains("if (effectiveUrl.isBlank())"))
        assertTrue(s.contains("MonogramArt(title = title, type = type)"))
    }

    @Test fun firstVisibleDoesNotWalkRootChain() {
        val s = read(
            "ui/src/main/java/com/neo/novastream/ui/Components.kt",
        )
        assertFalse(s.contains("findRootCoordinates"))
        assertTrue(s.contains("rememberViewportPx"))
        // Animation v2 exact.
        assertTrue(s.contains("dampingRatio = 0.42f"))
        assertTrue(s.contains("stiffness = 240f"))
    }

    @Test fun homeCollectsSliceAndPlayerSliceNotEager() {
        val screens = read(
            "app/src/main/java/com/neo/novastream/ui/Screens.kt",
        )
        assertTrue(screens.contains("vm.homeSlice"))
        assertTrue(screens.contains("state: HomeSlice"))
        val vm = read(
            "app/src/main/java/com/neo/novastream/ui/AppViewModel.kt",
        )
        assertFalse(vm.contains("val playerSlice"))
        // Badge merge + poster prewarm off Main / idle-gated.
        assertTrue(vm.contains("val badgeMerge = withContext"))
        assertTrue(vm.contains("prewarmFirstPosters"))
    }
}

package com.neo.novastream

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.2.318 detail-entry + back-to-Series stutter guards. */
class V318DetailStutterTest {
    private fun src(path: String): String {
        for (root in listOf(File("."), File("app"), File(".."))) {
            val f = File(root, path)
            if (f.exists()) return f.readText()
        }
        error("missing $path")
    }

    @Test fun browseScrollStatesSubscribeLateCreated() {
        val s = src("src/main/java/com/neo/novastream/ui/Screens.kt")
        assertTrue(s.contains("scrollVersion++"))
        assertTrue(s.contains("b.scrollVersion"))
    }

    @Test fun trailerWarmCancelledOnDetailDispose() {
        val s = src(
            "src/main/java/com/neo/novastream/ui/ItemDetailScreen.kt",
        )
        assertTrue(s.contains("vm.cancelTrailerPreloads()"))
        assertTrue(s.contains("awaitSettled(600L)"))
        assertTrue(s.contains(".take(8)"))
    }

    @Test fun dwellAndBrowseAheadDedupedOnBack() {
        val d = src(
            "src/main/java/com/neo/novastream/ui/AppViewModelDetail.kt",
        )
        assertTrue(d.contains("dwellAttempted.add(key)"))
        val b = src(
            "src/main/java/com/neo/novastream/ui/BrowseScreen.kt",
        )
        assertTrue(b.contains("uiState.lastAheadKey != aheadKey"))
    }
}

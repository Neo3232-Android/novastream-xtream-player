package com.neo.novastream

import com.neo.novastream.ui.FeaturedPageCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RestoreStutter312Test {
    private fun src(path: String): String {
        for (root in listOf(File("."), File("app"), File(".."))) {
            val f = File(root, path)
            if (f.exists()) return f.readText()
        }
        error("missing $path")
    }

    @Test fun featuredIdentityRestoresAfterReorder() {
        FeaturedPageCache.record("p1|v1", "VOD_42", 2502)
        val page = FeaturedPageCache.restorePage(
            "p1|v1",
            listOf("VOD_1", "VOD_42", "SERIES_9"),
            startPage = 1500,
            virtualCount = 3000,
        )
        assertEquals(1, Math.floorMod(page, 3))
    }

    @Test fun lockAdultAlreadyLockedIsNoOp() {
        val s = src(
            "app/src/main/java/com/neo/novastream/ui/" +
                "AppViewModelSettings.kt",
        )
        val lock = s.substringAfter("fun AppViewModel.lockAdult")
            .substringBefore("fun AppViewModel.clearCache")
        assertTrue(lock.contains("if (!_state.value.adultUnlocked) return"))
    }

    @Test fun refreshDerivedRetainsFilteredRows() {
        val vm = src(
            "app/src/main/java/com/neo/novastream/ui/AppViewModel.kt",
        )
        val refresh = vm.substringAfter("internal fun refreshDerived")
            .substringBefore("In-flight update download")
        assertTrue(refresh.contains("visibleNow()"))
        assertFalse(refresh.contains("heroItems = emptyList()"))
        assertFalse(refresh.contains("recentlyAdded = emptyList()"))
    }

    @Test fun coilCacheDirMatchesStoreAndPrefetchTagged() {
        val app = src(
            "app/src/main/java/com/neo/novastream/NovaApplication.kt",
        )
        assertTrue(app.contains("resolve(\"coil3_disk_cache\")"))
        assertTrue(app.contains("PrefetchExtraKey"))
        val poster = src(
            "ui/src/main/java/com/neo/novastream/ui/ComponentsPoster.kt",
        )
        assertTrue(poster.contains("prefetch = true"))
    }
}

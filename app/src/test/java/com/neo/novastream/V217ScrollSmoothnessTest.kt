package com.neo.novastream

import com.neo.novastream.ui.UiState
import com.neo.novastream.ui.toDownloadsSlice
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.2.217 scroll smoothness: Animation v2 spring/math exact,
 * every entering card once, no per-frame placement callbacks,
 * multi-source scroll gate, explicit poster cache keys, and
 * hot download/progress state kept off browse/settings roots.
 */
class V217ScrollSmoothnessTest {
    // Components.kt / Screens.kt split (audit J): read the
    // whole split package so guards follow the moved code.
    private fun read(vararg paths: String): String {
        val file = paths.map(::File).first { it.exists() }
        val dir = file.parentFile
        return dir.listFiles { f -> f.extension == "kt" }
            .orEmpty().sortedBy { it.name }
            .joinToString("\n") { it.readText() }
    }

    private fun components(): String = read(
        "ui/src/main/java/com/neo/novastream/ui/Components.kt",
        "../ui/src/main/java/com/neo/novastream/ui/Components.kt",
    )

    private fun screens(): String = read(
        "app/src/main/java/com/neo/novastream/ui/Screens.kt",
        "src/main/java/com/neo/novastream/ui/Screens.kt",
    )

    @Test
    fun animationV2SpringAndMathUnchanged() {
        val c = components()
        assertTrue(c.contains("dampingRatio = 0.42f"))
        assertTrue(c.contains("stiffness = 240f"))
        assertTrue(c.contains("translationY = rest * 190f"))
        assertFalse(c.contains("onFirstVisible"))
        assertTrue(c.contains("val motionKey"))
        assertTrue(c.contains("fun setSource(source: String"))
        assertFalse(c.contains("EntranceOnceGuard"))
    }

    @Test
    fun posterMemoryCacheKeyIsExplicitAndProbed() {
        val c = components()
        assertTrue(c.contains("posterCacheKey"))
        assertTrue(c.contains(".memoryCacheKey(posterCacheKey)"))
        assertTrue(
            c.contains(".placeholderMemoryCacheKey(posterCacheKey)"),
        )
        assertTrue(c.contains("heroCacheKey"))
    }

    @Test
    fun downloadsSliceIgnoresUnrelatedState() {
        val base = UiState(activeProfileId = "p1")
        val changed = base.copy(
            searchHistory = listOf("dune"),
            serverNotice = "hi",
        )
        assertEquals(
            base.toDownloadsSlice(),
            changed.toDownloadsSlice(),
        )
    }

    @Test
    fun searchUsesInMemoryWindowsAndHomeRowsHoisted() {
        val s = screens()
        assertTrue(s.contains("homeRowState(\"continue\")"))
        assertTrue(s.contains("gridItemsIndexed(\n                    liveWindow,"))
        assertTrue(s.contains("vm.downloadedKeys"))
        assertTrue(s.contains("ScrollGate.setSource(\"root\""))
    }
}

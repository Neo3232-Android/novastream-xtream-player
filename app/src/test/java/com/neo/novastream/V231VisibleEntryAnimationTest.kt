package com.neo.novastream

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.2.231: slow-scroll Animation v2 visible-entry start. */
class V231VisibleEntryAnimationTest {
    private fun src(path: String): String =
        listOf(File(path), File("../$path")).first { it.exists() }
            .readText()

    @Test
    fun springAndTransformsUnchanged() {
        val s = src(
            "ui/src/main/java/com/neo/novastream/ui/" +
                "ComponentsAnimation.kt",
        )
        assertTrue(s.contains("dampingRatio = 0.42f"))
        assertTrue(s.contains("stiffness = 240f"))
        assertTrue(s.contains("translationY = rest * 190f"))
        assertTrue(s.contains("rotationZ = rest * -8f"))
    }

    @Test
    fun gateIsGridLevelNotPerCardLayout() {
        val s = src(
            "ui/src/main/java/com/neo/novastream/ui/" +
                "ComponentsAnimation.kt",
        )
        assertTrue(s.contains("LocalEntranceVisibleKeys"))
        assertTrue(s.contains("snapshotFlow { motionKey in"))
        assertFalse(s.contains("onGloballyPositioned"))
        assertFalse(s.contains("onPlaced"))
        val browse = src(
            "app/src/main/java/com/neo/novastream/ui/BrowseScreen.kt",
        )
        assertTrue(browse.contains("visibleItemsInfo"))
        assertTrue(browse.contains("LocalEntranceVisibleKeys provides"))
    }

    @Test
    fun publishersEmitKeySetsNotIndexRanges() {
        // v1.2.326: refresh inserting a title into the
        // visible window keeps first/last indices identical;
        // an index-range flow never republishes and the new
        // card froze tilted until the 3s gate timeout.
        for (path in listOf(
            "app/src/main/java/com/neo/novastream/ui/BrowseScreen.kt",
            "app/src/main/java/com/neo/novastream/ui/SearchScreen.kt",
            "app/src/main/java/com/neo/novastream/ui/DownloadsScreen.kt",
        )) {
            val s = src(path)
            assertFalse(
                path,
                s.contains("firstOrNull()?.index ?: -1) to"),
            )
        }
    }
}

package com.neo.novastream

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Home-perf batch 2: Home horizontal rows and the Featured
 * pager report scrolling to ScrollGate, so background
 * rating/art/prefetch work yields during row flings and
 * Featured swipes (before, only the outer vertical list
 * reported, so queues competed with every row swipe).
 */
class HomePerfBatch2Test {

    private fun read(path: String): String =
        listOf(File(path), File("../$path"))
            .first { it.exists() }.readText()

    @Test
    fun homeRowsReportScrolling() {
        val home = read(
            "app/src/main/java/com/neo/novastream/ui/" +
                "HomeScreen.kt",
        )
        assertTrue(home.contains("homeRowScrollStates"))
        assertTrue(
            home.contains(
                "ScrollGate.setSource(\"home-rows\", it)",
            ),
        )
        assertTrue(
            home.contains(
                "ScrollGate.setSource(\"home-rows\", false)",
            ),
        )
    }

    @Test
    fun featuredPagerReportsScrolling() {
        val chrome = read(
            "app/src/main/java/com/neo/novastream/ui/" +
                "ScreensChrome.kt",
        )
        assertTrue(
            chrome.contains(
                "snapshotFlow { pagerState.isScrollInProgress }",
            ),
        )
        assertTrue(
            chrome.contains(
                "ScrollGate.setSource(\"featured\", it)",
            ),
        )
        assertTrue(
            chrome.contains(
                "ScrollGate.setSource(\"featured\", false)",
            ),
        )
    }
}

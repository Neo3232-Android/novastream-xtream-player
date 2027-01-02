package com.neo.novastream

import com.neo.novastream.ui.CatalogRouting
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V415StartupNoSwapTest {

    @Test
    fun startupDueRefreshNeverReplacesPaintedHome() {
        // Due automatic refresh, cache + Home painting:
        // background pill, never paint-then-loading swap.
        assertFalse(
            CatalogRouting.showLoadingScreen(
                manualRefresh = false, profileEdited = false,
                background = false, hasCache = true,
                homePainting = true,
            ),
        )
        // Manual Refresh now keeps Mohammed's exact
        // sequential loading screen.
        assertTrue(
            CatalogRouting.showLoadingScreen(
                manualRefresh = true, profileEdited = false,
                background = false, hasCache = true,
                homePainting = true,
            ),
        )
        // No cache first load: loading screen.
        assertTrue(
            CatalogRouting.showLoadingScreen(
                manualRefresh = false, profileEdited = false,
                background = false, hasCache = false,
                homePainting = false,
            ),
        )
        // Profile edit: loading screen.
        assertTrue(
            CatalogRouting.showLoadingScreen(
                manualRefresh = false, profileEdited = true,
                background = false, hasCache = true,
                homePainting = true,
            ),
        )
    }

    @Test
    fun startupAdmissionAndUpdateDialogWiring() {
        fun src(path: String) =
            listOf(File(path), File("../$path"))
                .first { it.exists() }.readText()
        val engine = src(
            "data/src/main/java/com/neo/novastream/data/" +
                "PerformanceEngine.kt",
        )
        val await = engine.substringAfter(
            "suspend fun awaitAdmission(",
        ).substringBefore("private suspend fun waitForAdmission")
        assertTrue(await.contains("while (true)"))
        assertTrue(
            await.contains("admit(lane, countDeferred = false)"),
        )
        val updater = src(
            "app/src/main/java/com/neo/novastream/ui/" +
                "AppViewModelUpdater.kt",
        )
        assertTrue(
            updater.contains("showUpdateDialog = manual && !suppressed"),
        )
        assertTrue(updater.contains("awaitIdleStrict(staggerMs = 2_000L)"))
    }
}

package com.neo.novastream

import com.neo.novastream.ui.TraceHomePerf
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.2.414 startup: first visible Home frame is final
 *  Featured (art+palettes+ghosts ready under splash). */
class V414StartupFeaturedTest {

    @Test
    fun startupFeaturedFirstFrameReady() {
        assertTrue(
            TraceHomePerf.featuredFirstFrameReady(
                entryFramesElapsed = 2,
                centreArtLoaded = true,
                ghostArtLoaded = true,
                palettesAssigned = true,
            ),
        )
        assertFalse(
            TraceHomePerf.featuredFirstFrameReady(
                2, centreArtLoaded = false,
                ghostArtLoaded = true,
                palettesAssigned = true,
            ),
        )
        assertFalse(
            TraceHomePerf.featuredFirstFrameReady(
                2, centreArtLoaded = true,
                ghostArtLoaded = true,
                palettesAssigned = false,
            ),
        )
        assertFalse(
            TraceHomePerf.featuredFirstFrameReady(
                1, centreArtLoaded = true,
                ghostArtLoaded = true,
                palettesAssigned = true,
            ),
        )
    }

    @Test
    fun startupFeaturedSourcesWired() {
        fun src(path: String) =
            listOf(File(path), File("../$path"))
                .first { it.exists() }.readText()
        val screens = src(
            "app/src/main/java/com/neo/novastream/ui/Screens.kt",
        )
        assertTrue(screens.contains("startupRevealed"))
        assertTrue(screens.contains("onFeaturedReady"))
        val chrome = src(
            "app/src/main/java/com/neo/novastream/ui/" +
                "ScreensChrome.kt",
        )
        assertTrue(chrome.contains("FeaturedBundlePrefs"))
        assertTrue(chrome.contains("onFirstFrameReady"))
        val vm = src(
            "app/src/main/java/com/neo/novastream/ui/" +
                "AppViewModel.kt",
        )
        assertTrue(vm.contains("Session freeze"))
        val home = src(
            "app/src/main/java/com/neo/novastream/ui/" +
                "HomeScreen.kt",
        )
        assertTrue(home.contains("home_quick_reserve"))
    }
}

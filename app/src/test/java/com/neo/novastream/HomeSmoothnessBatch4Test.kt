package com.neo.novastream

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch 4 (audit1 #12-#19): Home/Featured smoothness.
 * Source guards in the repo's existing style: these pin the
 * allocation/clock fixes so a later edit cannot silently
 * reintroduce per-draw brushes, three glow clocks, the
 * full-bitmap sampling copy, or the 4/host Coil cap.
 * Visible-look items (#11 hero transition, dots layout
 * animation, avatar crossfade) are deliberately untouched.
 */
class HomeSmoothnessBatch4Test {

    private fun src(path: String) = java.io.File(path).readText()

    @Test
    fun featuredBrushesRememberedAndPanelBrushCached() {
        val chrome = src(
            "src/main/java/com/neo/novastream/ui/ScreensChrome.kt",
        )
        assertTrue(chrome.contains("val aurora = remember(artPalette)"))
        assertTrue(chrome.contains("val panelBrushCache = remember"))
        assertTrue(chrome.contains("drawRect(panelBrush())"))
        // No per-draw gradient allocation left in the page.
        assertFalse(
            chrome.contains(
                "drawRect(\n                            Brush.linearGradient(",
            ),
        )
        assertTrue(chrome.contains("heroDotIdleBrush"))
    }

    @Test
    fun oneSharedGlowClockWithDriverElection() {
        val anim = src(
            "src/main/java/com/neo/novastream/ui/effects/" +
                "EffectAnimation.kt",
        )
        assertTrue(anim.contains("object SharedEffectClock"))
        assertTrue(anim.contains("compareAndSet(false, true)"))
        assertTrue(anim.contains("repeatOnLifecycle"))
        // Per-instance clock state is gone.
        assertFalse(
            anim.contains(
                "var timeSeconds by mutableFloatStateOf(0f)\n" +
                    "        internal set",
            ),
        )
    }

    @Test
    fun samplingScaleDrawsDirectlyWithCopyFallback() {
        val poster = src(
            "../ui/src/main/java/com/neo/novastream/ui/" +
                "ComponentsPoster.kt",
        )
        // Sampling moved to the Colour Engine
        // (ui/colour/ColourExtraction.kt, 2026-12-29).
        val extraction = src(
            "../ui/src/main/java/com/neo/novastream/ui/" +
                "colour/ColourExtraction.kt",
        )
        assertTrue(extraction.contains("fun sampleFrom("))
        assertTrue(extraction.contains("canvas.drawBitmap("))
        // Hardware bitmaps copy to software first: drawing
        // them into a software canvas throws on many
        // devices and silently lost the art colour.
        assertTrue(extraction.contains("Bitmap.Config.HARDWARE"))
        assertTrue(poster.contains("sampledColorInFlight"))
        assertFalse(extraction.contains("createScaledBitmap(\n            software"))
    }

    @Test
    fun coilPerHostRaisedAndShimmerBrushCached() {
        // v1.2.310: Coil factory moved to NovaApplication
        // (Factory on MainActivity was never invoked).
        val main = src(
            "src/main/java/com/neo/novastream/" +
                "NovaApplication.kt",
        )
        assertTrue(main.contains("maxRequestsPerHost = 8"))
        assertTrue(
            main.contains("SingletonImageLoader.Factory"),
        )
        val poster = src(
            "../ui/src/main/java/com/neo/novastream/ui/" +
                "ComponentsPoster.kt",
        )
        assertTrue(poster.contains("val shimmerBrush = remember"))
    }

    @Test
    fun greetingCachedWithPostFontRemeasure() {
        val home = src(
            "src/main/java/com/neo/novastream/ui/HomeScreen.kt",
        )
        assertTrue(home.contains("var measureTick by remember(greeting)"))
        assertTrue(home.contains("kotlinx.coroutines.delay(400)"))
        assertTrue(
            home.contains(
                "greeting, base, density, measureTick,",
            ),
        )
    }

    @Test
    fun downloadsPlayableStatGatedAndLambdasRemembered() {
        val downloads = src(
            "src/main/java/com/neo/novastream/ui/" +
                "DownloadsScreen.kt",
        )
        assertTrue(downloads.contains("val newlySuccessful"))
        assertTrue(
            downloads.contains("if (newlySuccessful || firstPoll)"),
        )
        val feature = src(
            "src/main/java/com/neo/novastream/ui/FeatureScreens.kt",
        )
        assertTrue(
            feature.contains("val onClick = remember(item, filtered)"),
        )
        assertTrue(
            feature.contains(
                "val onClick = remember(streamItem, view)",
            ),
        )
    }
}

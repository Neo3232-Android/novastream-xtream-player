package com.neo.novastream

import com.neo.novastream.ui.effects.ambientRingRects
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.2.413 120Hz overhaul behaviour: reach-limited glow
 *  ring covers every point within reach and shades far
 *  less than the full pad; exact design sources present. */
class V413Fast120Test {

    @Test
    fun fast120GlowRingReachLimited() {
        val w = 990f; val h = 935f; val pad = 143f
        val reach = 80f
        val rects = ambientRingRects(w, h, pad, 99f, reach = reach)
        fun covered(x: Float, y: Float) = rects.any {
            x >= it.left && x <= it.right &&
                y >= it.top && y <= it.bottom
        }
        // Every point within reach of the card is covered.
        assertTrue(covered(-reach + 1, h / 2))
        assertTrue(covered(w + reach - 1, h / 2))
        assertTrue(covered(w / 2, -reach + 1))
        assertTrue(covered(w / 2, h + reach - 1))
        assertTrue(covered(1f, 1f))
        // Beyond reach (alpha zero) is not shaded.
        assertTrue(!covered(-pad + 1, h / 2))
        assertTrue(!covered(w / 2, -pad + 1))
        val area = rects.sumOf { it.area.toDouble() }
        val fullPadArea = ambientRingRects(w, h, pad, 99f)
            .sumOf { it.area.toDouble() }
        assertTrue(area < fullPadArea * 0.65)
    }

    @Test
    fun fast120SourcesWired() {
        fun src(path: String) = listOf(File(path), File("../$path")).first { it.exists() }.readText()
        val home = src(
            "app/src/main/java/com/neo/novastream/ui/HomeScreen.kt"
        )
        assertTrue(home.contains("LazyLayoutCacheWindow"))
        assertTrue(home.contains("seeAllState.value == null"))
        val app = src(
            "app/src/main/java/com/neo/novastream/NovaApplication.kt"
        )
        assertTrue(app.contains("decoderCoroutineContext"))
        assertTrue(app.contains("limitedParallelism(3)"))
        val engine = src(
            "data/src/main/java/com/neo/novastream/data/" +
                "PerformanceEngine.kt"
        )
        assertTrue(engine.contains("admission race"))
        val refresh = src(
            "ui/src/main/java/com/neo/novastream/ui/RefreshRate.kt"
        )
        assertTrue(refresh.contains("preferredRefreshRate"))
    }
}

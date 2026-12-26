package com.neo.novastream

import com.neo.novastream.ui.effects.ambientRingRects
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Home-perf batch 1: Featured glow shader draws only the
 * visible ring, never the card interior the opaque card
 * covers. Same fragCoord space = identical visible pixels.
 */
class HomePerfBatch1Test {

    // GT 6-ish Featured card: ~360x340dp at density 2.75,
    // pad 36dp, radius 28dp.
    private val w = 990f
    private val h = 935f
    private val pad = 99f
    private val radius = 77f

    @Test
    fun ringCoversEveryVisibleGlowPoint() {
        val rects = ambientRingRects(w, h, pad, radius)
        fun covered(x: Float, y: Float) = rects.any {
            x >= it.left && x <= it.right &&
                y >= it.top && y <= it.bottom
        }
        // Outside the card, inside the padded layer.
        assertTrue(covered(-pad + 1, h / 2))
        assertTrue(covered(w + pad - 1, h / 2))
        assertTrue(covered(w / 2, -pad + 1))
        assertTrue(covered(w / 2, h + pad - 1))
        assertTrue(covered(-pad + 1, -pad + 1))
        assertTrue(covered(w + pad - 1, h + pad - 1))
        // Rounded-corner cutouts inside the bounding box.
        assertTrue(covered(1f, 1f))
        assertTrue(covered(w - 1, 1f))
        assertTrue(covered(1f, h - 1))
        assertTrue(covered(w - 1, h - 1))
    }

    @Test
    fun ringNeverShadesCardInterior() {
        val rects = ambientRingRects(w, h, pad, radius)
        fun covered(x: Float, y: Float) = rects.any {
            x >= it.left && x <= it.right &&
                y >= it.top && y <= it.bottom
        }
        // Centre and mid-edge interior are under the opaque
        // card: shading them was the wasted ~60%.
        assertTrue(!covered(w / 2, h / 2))
        assertTrue(!covered(w / 2, radius + 10))
        assertTrue(!covered(radius + 10, h / 2))
        assertTrue(!covered(w - radius - 10, h - radius - 10))
    }

    @Test
    fun ringAreaIsMuchSmallerThanFullRect() {
        val rects = ambientRingRects(w, h, pad, radius)
        val ringArea = rects.sumOf { it.area.toDouble() }
        val fullArea = (w + pad * 2) * (h + pad * 2)
        assertTrue(
            "ring $ringArea vs full $fullArea",
            ringArea < fullArea * 0.55,
        )
    }

    @Test
    fun degenerateSizesStaySafe() {
        assertEquals(
            0,
            ambientRingRects(0f, 0f, 0f, 0f).size,
        )
        // Radius larger than the card clamps, never inverts.
        val rects = ambientRingRects(100f, 80f, 10f, 500f)
        assertTrue(rects.all { it.right > it.left })
        assertTrue(rects.all { it.bottom > it.top })
    }

    @Test
    fun shaderDrawUsesRingNotFullRect() {
        val file = listOf(
            File(
                "app/src/main/java/com/neo/novastream/ui/" +
                    "effects/AmbientEffect.kt",
            ),
            File(
                "../app/src/main/java/com/neo/novastream/ui/" +
                    "effects/AmbientEffect.kt",
            ),
        ).first { it.exists() }
        val source = file.readText()
        assertTrue(source.contains("ambientRingRects("))
        assertTrue(
            !source.contains(
                "size = Size(w + padPx * 2f, h + padPx * 2f)",
            ),
        )
    }
}

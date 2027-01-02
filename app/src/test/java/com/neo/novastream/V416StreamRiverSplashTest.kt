package com.neo.novastream

import com.neo.novastream.ui.StreamRiverSplash
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class V416StreamRiverSplashTest {

    @Test
    fun streamRiverSplashIgnitesAtBendThenWordmark() {
        // River starts empty, completes by end of sting.
        assertEquals(0f, StreamRiverSplash.flowAt(0f), 0.001f)
        assertEquals(1f, StreamRiverSplash.flowAt(1f), 0.001f)
        // Flow is monotonic (light never runs backwards).
        var prev = 0f
        for (i in 0..100) {
            val f = StreamRiverSplash.flowAt(i / 100f)
            assertTrue("flow monotonic at $i", f >= prev)
            prev = f
        }
        // Logo must not ignite before the light head reaches
        // the bend beside it (flow >= ~0.4 in preview space).
        assertEquals(0f, StreamRiverSplash.igniteAt(0.40f), 0.001f)
        assertTrue(
            StreamRiverSplash.flowAt(0.42f) >= 0.35f,
        )
        assertEquals(1f, StreamRiverSplash.igniteAt(1f), 0.001f)
        // Wordmark rises only after logo ignition is underway.
        assertEquals(0f, StreamRiverSplash.textAt(0.65f), 0.001f)
        assertTrue(StreamRiverSplash.igniteAt(0.70f) > 0.5f)
        assertEquals(1f, StreamRiverSplash.textAt(1f), 0.001f)
        // Fast sting: never delays Home reveal.
        assertTrue(StreamRiverSplash.DURATION_MS <= 1_400)
        // River bend passes right of the centred logo like the
        // approved preview; curve spans beyond both edges.
        val w = 466f; val h = 1024f
        val bend = StreamRiverSplash.riverPoint(0.40f, w, h)
        assertTrue(bend.x > w / 2f)
        assertTrue(
            StreamRiverSplash.riverPoint(0f, w, h).y < 0f,
        )
        assertTrue(
            StreamRiverSplash.riverPoint(1f, w, h).y > h,
        )
        // Logo sits upper-centre, preview proportions.
        assertTrue(StreamRiverSplash.LOGO_CY in 0.35f..0.45f)
        assertTrue(StreamRiverSplash.LOGO_SIZE_W in 0.5f..0.65f)
    }
}

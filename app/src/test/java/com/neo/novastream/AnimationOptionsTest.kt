package com.neo.novastream

import com.neo.novastream.data.AppSettings
import com.neo.novastream.ui.AnimationPrefs
import com.neo.novastream.ui.ScrollEntranceGate
import com.neo.novastream.ui.scrollMotionSpec
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimationOptionsTest {
    @Test fun defaultsAndSixOptionsEach() {
        assertEquals("Animation v2", AppSettings().scrollAnimation)
        assertEquals("Animation v2", AppSettings().tapAnimation)
        assertEquals(6, AnimationPrefs.scrollOptions.size)
        assertEquals(6, AnimationPrefs.tapOptions.size)
        assertEquals("Off", AnimationPrefs.scrollOptions.last())
        assertEquals("Off", AnimationPrefs.tapOptions.last())
    }

    @Test fun scrollEntranceClaimsOncePerStyleAndOffNever() {
        ScrollEntranceGate.resetForTest()
        // Card entering while scrolling animates first time...
        assertTrue(ScrollEntranceGate.claim("SERIES_1", "Silk Glide"))
        // ...revisit paints instantly (smoothness)...
        assertFalse(ScrollEntranceGate.claim("SERIES_1", "Silk Glide"))
        // ...a newly scrolled-to card still animates...
        assertTrue(ScrollEntranceGate.claim("SERIES_2", "Silk Glide"))
        // ...picking a new style replays entrances...
        assertTrue(ScrollEntranceGate.claim("SERIES_1", "Tilt Flow"))
        assertTrue(ScrollEntranceGate.claim("SERIES_1", "Cascade"))
        assertTrue(ScrollEntranceGate.claim("SERIES_1", "Parallax Depth"))
        assertTrue(ScrollEntranceGate.claim("SERIES_1", "Animation v2"))
        // ...and Off is always instant.
        assertFalse(ScrollEntranceGate.claim("SERIES_9", "Off"))
    }

    @Test fun nonDefaultScrollStylesAreClearlyNoticeableAndDistinct() {
        val styles = listOf(
            "Silk Glide", "Cascade", "Parallax Depth", "Tilt Flow",
        )
        val specs = styles.map { scrollMotionSpec(it, 4) }
        // Comparable travel to the default's 190px rise, never the
        // old 58-128px whispers Mohammed could not see.
        specs.forEach { spec ->
            assertTrue(spec.risePx >= 185f)
            assertTrue(abs(1f - spec.startScaleX) >= 0.18f)
            assertTrue(
                spec.durationMs >= 750 || spec.springStiffness in 1f..200f,
            )
        }
        assertEquals(styles.size, specs.distinct().size)
        // Cascade really staggers by column.
        assertTrue(
            scrollMotionSpec("Cascade", 3).delayMs <
                scrollMotionSpec("Cascade", 4).delayMs,
        )
        assertTrue(
            scrollMotionSpec("Cascade", 4).delayMs <
                scrollMotionSpec("Cascade", 5).delayMs,
        )
        // Parallax grows from larger; the others rise from smaller.
        assertTrue(scrollMotionSpec("Parallax Depth", 4).startScaleX > 1.15f)
        assertTrue(scrollMotionSpec("Tilt Flow", 4).rotationXDeg >= 28f)
    }

    @Test fun defaultScrollSpecUnchangedAndOffIsIdentity() {
        val d = scrollMotionSpec("Animation v2", 4)
        assertEquals(190f, d.risePx)
        assertEquals(-72f, d.driftXPx)
        assertEquals(0.68f, d.startScaleX)
        assertEquals(0.78f, d.startScaleY)
        assertEquals(16f, d.rotationXDeg)
        assertEquals(14f, d.rotationYDeg)
        assertEquals(-8f, d.rotationZDeg)
        assertEquals(0.42f, d.springDamping)
        assertEquals(240f, d.springStiffness)
        val off = scrollMotionSpec("Off", 4)
        assertEquals(0f, off.risePx)
        assertEquals(1f, off.startScaleX)
        assertEquals(0L, off.delayMs)
    }
}

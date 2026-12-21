package com.neo.novastream

import com.neo.novastream.data.AppSettings
import com.neo.novastream.ui.AnimationPrefs
import com.neo.novastream.ui.ScrollEntranceGate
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
}

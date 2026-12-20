package com.neo.novastream

import com.neo.novastream.data.AppSettings
import com.neo.novastream.ui.AnimationPrefs
import org.junit.Assert.assertEquals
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
}

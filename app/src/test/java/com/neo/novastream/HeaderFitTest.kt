package com.neo.novastream

import com.neo.novastream.ui.greetingOpticalOffsetDp
import com.neo.novastream.ui.headerTextAvailablePx
import com.neo.novastream.ui.headerTextFit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HeaderFitTest {
    @Test
    fun `full Mohamed Hydra fits without shrinking at normal size`() {
        // ~105dp measured, ~116dp available after chevron+gap.
        assertEquals(1f, headerTextFit(105, 116f), 0.001f)
    }

    @Test
    fun `name shrinks instead of cutoff at 160 percent text`() {
        // 105dp at 160% font scale measures ~168dp.
        val fit = headerTextFit(168, 116f)
        assertTrue(fit < 1f)
        assertTrue(168 * fit <= 116f + 0.5f)
    }

    @Test
    fun `truly long server name floors then ellipsizes`() {
        assertEquals(0.60f, headerTextFit(400, 116f), 0.001f)
    }

    @Test
    fun `greeting shrinks inside column never reaching refresh`() {
        val fit = headerTextFit(220, 140f, minScale = 0.55f)
        assertTrue(220 * fit <= 140f + 0.5f)
    }

    @Test
    fun `reserved chevron and gap always subtracted`() {
        assertEquals(116f, headerTextAvailablePx(140f, 24f), 0.001f)
        assertEquals(0f, headerTextAvailablePx(20f, 24f), 0.001f)
    }

    @Test
    fun `greeting optical nudge is 2dp and mirrors in rtl`() {
        assertEquals(-2f, greetingOpticalOffsetDp(rtl = false), 0.001f)
        assertEquals(2f, greetingOpticalOffsetDp(rtl = true), 0.001f)
    }

    @Test
    fun `zero measurements are safe`() {
        assertEquals(1f, headerTextFit(0, 116f), 0.001f)
        assertEquals(1f, headerTextFit(105, 0f), 0.001f)
    }
}

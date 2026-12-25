package com.neo.novastream

import com.neo.novastream.ui.featuredGlowBloomAlpha
import com.neo.novastream.ui.featuredGlowDimFactor
import com.neo.novastream.ui.featuredGlowIdleAlpha
import com.neo.novastream.ui.featuredGlowSpreadDp
import com.neo.novastream.ui.featuredGlowTouchFraction
import com.neo.novastream.ui.featuredGlowTouchShift
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeaturedGlowTest {
    @Test
    fun `idle glow is balanced - visible, never overwhelming`() {
        // Mohammed: not so subtle, not overwhelming.
        assertEquals(0.30f, featuredGlowIdleAlpha(0f), 0.001f)
        assertEquals(0.42f, featuredGlowIdleAlpha(1f), 0.001f)
        assertTrue(featuredGlowIdleAlpha(0.5f) in 0.30f..0.45f)
    }

    @Test
    fun `breathing stays inside the balanced band`() {
        assertEquals(0.30f, featuredGlowIdleAlpha(-1f), 0.001f)
        assertEquals(0.42f, featuredGlowIdleAlpha(2f), 0.001f)
    }

    @Test
    fun `touch bloom brightens and spreads, release settles to idle`() {
        assertEquals(0f, featuredGlowBloomAlpha(0f), 0.001f)
        assertEquals(0.42f, featuredGlowBloomAlpha(1f), 0.001f)
        assertEquals(30f, featuredGlowSpreadDp(0f), 0.001f)
        assertEquals(42f, featuredGlowSpreadDp(1f), 0.001f)
        assertTrue(featuredGlowSpreadDp(0.5f) > featuredGlowSpreadDp(0f))
    }

    @Test
    fun `scrolling reduces the glow, centred page is full`() {
        assertEquals(1f, featuredGlowDimFactor(scrolling = false, 0f), 0.001f)
        assertEquals(0.45f, featuredGlowDimFactor(scrolling = true, 0f), 0.001f)
    }

    @Test
    fun `off-centre pages glow softer so pages never double up`() {
        assertEquals(0.45f, featuredGlowDimFactor(scrolling = false, 1f), 0.001f)
        assertTrue(
            featuredGlowDimFactor(scrolling = false, 0.5f) <
                featuredGlowDimFactor(scrolling = false, 0f),
        )
        assertEquals(0.45f, featuredGlowDimFactor(scrolling = false, 5f), 0.001f)
    }

    @Test
    fun `touch fraction clamps inside the card`() {
        assertEquals(0f, featuredGlowTouchFraction(-50f, 400f), 0.001f)
        assertEquals(0.5f, featuredGlowTouchFraction(200f, 400f), 0.001f)
        assertEquals(1f, featuredGlowTouchFraction(900f, 400f), 0.001f)
        assertEquals(0.5f, featuredGlowTouchFraction(10f, 0f), 0.001f)
    }

    @Test
    fun `touch colour shift mirrors in arabic rtl`() {
        assertEquals(0f, featuredGlowTouchShift(0f, rtl = false), 0.001f)
        assertEquals(1f, featuredGlowTouchShift(1f, rtl = false), 0.001f)
        assertEquals(1f, featuredGlowTouchShift(0f, rtl = true), 0.001f)
        assertEquals(0f, featuredGlowTouchShift(1f, rtl = true), 0.001f)
        assertEquals(0.5f, featuredGlowTouchShift(0.5f, rtl = true), 0.001f)
    }
}

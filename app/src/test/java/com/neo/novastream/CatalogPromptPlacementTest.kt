package com.neo.novastream

import com.neo.novastream.ui.CatalogPromptPlacement
import com.neo.novastream.ui.Section
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Catalog update popup: bottom-right above nav, browsing
 * only, never playing (Mohammed screenshot 2027-01-02). */
class CatalogPromptPlacementTest {

    private fun visible(
        section: Section = Section.HOME,
        playing: Boolean = false,
        detailOpen: Boolean = false,
        overlayOpen: Boolean = false,
        updating: Boolean = false,
    ) = CatalogPromptPlacement.visible(
        prompt = true,
        section = section,
        playing = playing,
        detailOpen = detailOpen,
        actorOpen = false,
        overlayOpen = overlayOpen,
        updating = updating,
    )

    @Test
    fun catalogPromptBottomRightAboveNavBrowsingOnly() {
        // Just above nav panel, not floating over Featured:
        // content Box already reserves the bottom bar.
        assertTrue(CatalogPromptPlacement.BOTTOM_PADDING_DP <= 16)
        assertEquals(16, CatalogPromptPlacement.END_PADDING_DP)
        assertEquals(
            0.82f, CatalogPromptPlacement.WIDTH_FRACTION, 0.001f,
        )
        assertTrue(
            CatalogPromptPlacement.visible(
                prompt = true, section = Section.HOME,
                playing = false, detailOpen = false,
                actorOpen = false, overlayOpen = false,
                updating = false,
            ),
        )
        assertTrue(visible(Section.VOD))
        assertTrue(visible(Section.SERIES))
        assertTrue(visible(Section.SEARCH))
        assertFalse(visible(Section.LIVE))
        assertFalse(visible(Section.SETTINGS))
        assertFalse(visible(playing = true))
        assertFalse(visible(detailOpen = true))
        assertFalse(visible(overlayOpen = true))
        assertFalse(visible(updating = true))
    }
}

package com.neo.novastream

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import com.neo.novastream.data.ArtSlot
import com.neo.novastream.data.UiArtDecision
import com.neo.novastream.data.freezeHeroWideLayout
import com.neo.novastream.ui.L10n
import com.neo.novastream.ui.arabicTrackingSafe
import com.neo.novastream.ui.effectiveFontScale
import com.neo.novastream.ui.isRtlText
import com.neo.novastream.ui.shrinkNeedsEllipsis
import com.neo.novastream.ui.shrinkToFitScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch 3 (v1.2.304): poster state keying + detail hero
 * freeze + Arabic/large-font fitted guards
 * (audit1 #3 #4 #5 #6 #7 #38 #39 #40). Design at 100%
 * unchanged; candidate until GT 6 verdict.
 */
class PosterArabicLargeBatch3Test {

    // #3: failed/loadedCover are remembered by
    // decision.cacheKey, so a new picture gets fresh load
    // state while the same picture keeps it.
    @Test
    fun posterStateKeyChangesWithPicture() {
        val provider = UiArtDecision(
            identityKey = "p|VOD|1",
            slot = ArtSlot.POSTER_GRID,
            url = "https://img/provider.jpg",
        )
        val landed = provider.copy(
            url = "https://image.tmdb.org/t/p/w342/real.jpg",
        )
        assertTrue(provider.cacheKey != landed.cacheKey)
        assertEquals(
            provider.cacheKey,
            provider.copy().cacheKey,
        )
    }

    // #4: pending never locks, first real art locks, later
    // shapes (quality copy / newer record) never flip it.
    @Test
    fun heroLayoutLocksOnFirstRealArt() {
        assertNull(freezeHeroWideLayout(null, true, true))
        assertNull(freezeHeroWideLayout(null, false, true))
        assertEquals(
            false,
            freezeHeroWideLayout(null, false, false),
        )
        assertEquals(
            true,
            freezeHeroWideLayout(null, true, false),
        )
        assertEquals(
            false,
            freezeHeroWideLayout(false, true, false),
        )
        assertEquals(
            true,
            freezeHeroWideLayout(true, false, true),
        )
    }

    // #5: guards see system x in-app; 100%/100% is exact.
    @Test
    fun effectiveScaleCombinesSystemAndInApp() {
        assertEquals(1f, effectiveFontScale(1f, 1f), 0.001f)
        assertEquals(1.6f, effectiveFontScale(1f, 1.6f), 0.001f)
        assertTrue(effectiveFontScale(1f, 1.6f) >= 1.3f)
        assertEquals(1.3f, effectiveFontScale(1.3f, 1f), 0.001f)
        // In-app value is clamped to the settings range.
        assertEquals(1.6f, effectiveFontScale(1f, 3f), 0.001f)
        assertEquals(0.85f, effectiveFontScale(1f, 0.1f), 0.001f)
    }

    // #7: below the old 0.55 floor the text now shrinks to
    // fit; only under 0.40 does ellipsis take over.
    @Test
    fun shrinkFloorLowerAndEllipsisLastResort() {
        // Ratio 0.50: fits by shrinking, no spill, no dots.
        assertEquals(
            0.50f,
            shrinkToFitScale(500f, 990),
            0.01f,
        )
        assertFalse(shrinkNeedsEllipsis(500f, 990))
        // Ratio ~0.30: floor size + ellipsis, never spill.
        assertEquals(
            0.40f,
            shrinkToFitScale(300f, 990),
            0.001f,
        )
        assertTrue(shrinkNeedsEllipsis(300f, 990))
        // Already fits: untouched.
        assertEquals(1f, shrinkToFitScale(2000f, 990), 0.001f)
        assertFalse(shrinkNeedsEllipsis(2000f, 990))
        assertEquals(1f, shrinkToFitScale(0f, 990), 0.001f)
    }

    // #40: digits/punctuation are weak; first strong wins.
    @Test
    fun rtlTextUsesFirstStrongCharacter() {
        assertFalse("١٢٣ Movie".isRtlText())
        assertTrue("١٢٣ فيلم".isRtlText())
        assertFalse("... 123 Movie".isRtlText())
        assertTrue("... 123 فيلم".isRtlText())
        assertFalse("١٢٣".isRtlText())
        assertTrue("الشبيهان السوري".isRtlText())
        assertFalse("Stranger Things".isRtlText())
        assertFalse("".isRtlText())
    }

    // #38: Arabic text loses tracking, Latin keeps it exact.
    @Test
    fun arabicTrackingZeroedLatinKept() {
        val style = TextStyle(
            fontSize = 12.sp,
            letterSpacing = 0.6.sp,
        )
        val wasArabic = L10n.arabic
        try {
            L10n.arabic = false
            assertEquals(
                0f,
                style.arabicTrackingSafe("فيلم")
                    .letterSpacing.value,
                0.001f,
            )
            assertEquals(
                0.6f,
                style.arabicTrackingSafe("Movie")
                    .letterSpacing.value,
                0.001f,
            )
            L10n.arabic = true
            assertEquals(
                0f,
                style.arabicTrackingSafe("Movie")
                    .letterSpacing.value,
                0.001f,
            )
        } finally {
            L10n.arabic = wasArabic
        }
    }

    // #39: stored in-app language beats system for
    // background notifications; blank follows system.
    @Test
    fun backgroundLanguageSeedDecision() {
        assertTrue(L10n.isArabicFor("ar", "en"))
        assertFalse(L10n.isArabicFor("en", "ar"))
        assertTrue(L10n.isArabicFor("", "ar"))
        assertFalse(L10n.isArabicFor("", "en"))
        assertTrue(L10n.isArabicFor("ar-EG", "en"))
    }
}

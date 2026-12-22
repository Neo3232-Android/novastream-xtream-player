package com.neo.novastream

import androidx.compose.ui.graphics.Color
import com.neo.novastream.data.AppSettings
import com.neo.novastream.ui.NovaColors
import com.neo.novastream.ui.accentColor
import com.neo.novastream.ui.contrastRatio
import com.neo.novastream.ui.readableOn
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Backlog D theme tests, moved verbatim from :app's BacklogDTest
 *  with Theme.kt (feature-modules batch): they exercise Theme-
 *  internal accent/contrast helpers, so they live in :ui's tests. */
class BacklogDThemeTest {

    @After
    fun restore() {
        NovaColors.applyTheme("indigo", "Nova")
    }


    @Test
    fun packDoesNotTintBackgroundTextOrBackdrop() {
        NovaColors.applyPack("Nova")
        val novaBackdrop = NovaColors.backdropGradient
        val novaLightBackdrop = NovaColors.lightBackdropGradient
        for (pack in AppSettings.THEME_PACKS) {
            NovaColors.applyPack(pack)
            // Background + text neutral in every pack.
            assertEquals(Color(0xFF05050A), NovaColors.Ink)
            assertEquals(Color(0xFF0B0B16), NovaColors.InkRaised)
            assertEquals(Color(0xFFC9C9DC), NovaColors.TextSecondary)
            assertEquals(Color(0xFFA7A7BE), NovaColors.TextTertiary)
            assertEquals(Color(0xFFF6F6FB), NovaColors.lightBackground)
            // Backdrop gradients identical to Nova (no wash).
            assertEquals(novaBackdrop, NovaColors.backdropGradient)
            assertEquals(novaLightBackdrop, NovaColors.lightBackdropGradient)
        }
        // But card surfaces still carry the pack, distinctly.
        val cards = AppSettings.THEME_PACKS.map { pack ->
            NovaColors.applyPack(pack)
            NovaColors.InkCard
        }
        assertEquals(cards.size, cards.distinct().size)
    }

    @Test
    fun amoledIsTrueBlackAndReversible() {
        NovaColors.applyPack("Emerald", amoled = true)
        assertEquals(Color.Black, NovaColors.Ink)
        assertEquals(Color.Black, NovaColors.InkRaised)
        assertEquals(Color(0xFF050505), NovaColors.InkCard)
        // Back to the exact non-AMOLED pack palette.
        NovaColors.applyPack("Emerald", amoled = false)
        assertEquals(Color(0xFF0A2018), NovaColors.InkCard)
        assertEquals(Color(0xFF05050A), NovaColors.Ink)
    }

    @Test
    fun lightPackSurfacesAreLightAndReadable() {
        for (pack in AppSettings.THEME_PACKS) {
            NovaColors.applyPack(pack)
            // Light surfaces really are light in every pack...
            assertTrue(
                contrastRatio(Color(0xFF12121F), NovaColors.lightSurface) >= 4.5f
            )
            assertTrue(
                contrastRatio(Color(0xFF12121F), NovaColors.lightBackground) >= 4.5f
            )
            assertTrue(
                contrastRatio(Color(0xFF3D3D55), NovaColors.lightSurfaceVariant) >= 4.5f
            )
            // ...and dark text tokens stay readable on dark ink.
            assertTrue(contrastRatio(NovaColors.TextSecondary, NovaColors.Ink) >= 4.5f)
            assertTrue(contrastRatio(NovaColors.TextTertiary, NovaColors.Ink) >= 4.5f)
        }
        // Light surfaces differ per pack (subtle tint exists).
        val surfaces = AppSettings.THEME_PACKS.map { pack ->
            NovaColors.applyPack(pack)
            NovaColors.lightSurfaceVariant
        }
        assertTrue(surfaces.distinct().size > 1)
    }

    @Test
    fun readableOnPicksContrastSafeForeground() {
        // White on amber/teal/indigo accents was 1.9-3.0:1.
        for (accent in AppSettings.ACCENTS) {
            val bg = accentColor(accent)
            assertTrue(
                "$accent onPrimary contrast",
                contrastRatio(readableOn(bg), bg) >= 4.5f,
            )
            for (trioColor in NovaColors.accentTrio(accent)) {
                assertTrue(contrastRatio(readableOn(trioColor), trioColor) >= 4.5f)
            }
        }
        assertEquals(Color.Black, readableOn(Color(0xFFF59E0B)))
        assertEquals(Color.White, readableOn(Color(0xFF12121F)))
        // Badge contrast fixes.
        assertTrue(contrastRatio(Color.White, NovaColors.LiveRed) >= 4.5f)
        assertNotEquals(Color(0xFFEF4444), NovaColors.LiveRed)
    }

    @Test
    fun nebulaDefaultUnchanged() {
        val defaults = AppSettings()
        assertEquals("Nebula Silk", defaults.designTheme)
        assertEquals("Nova", defaults.themePack)
        assertEquals(false, defaults.amoledBlack)
    }
}

package com.neo.novastream

import androidx.compose.ui.graphics.Color
import com.neo.novastream.data.AppSettings
import com.neo.novastream.ui.NovaColors
import com.neo.novastream.ui.accentColor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AccentColorTest {

    @After
    fun restoreSignature() {
        NovaColors.applyTheme("deepocean", "Nova")
    }

    @Test
    fun deepOceanGlowIsFirstDefaultWithExactPreviewStops() {
        assertEquals("deepocean", AppSettings.ACCENTS.first())
        assertEquals("deepocean", AppSettings.DEFAULT_ACCENT)
        assertTrue("midnight" !in AppSettings.ACCENTS)
        val palette = NovaColors.accentPalette("deepocean")
        assertEquals(
            listOf(
                Color(0xFF061E3A), Color(0xFF075985),
                Color(0xFF0369A1), Color(0xFF0E7490),
            ),
            palette.stops,
        )
        // Dark single-color roles brighten for readability;
        // gradient stops above stay exact.
        assertEquals(Color(0xFF38BDF8), palette.startRole)
        assertEquals(Color(0xFF22D3EE), palette.midRole)
        assertEquals(Color(0xFF0EA5E9), palette.endRole)
        // Bright cyan is edge/glow only, never a filled stop.
        assertEquals(Color(0xFF67E8F9), palette.glow)
        val light = NovaColors.accentPalette("deepocean", dark = false)
        assertEquals(palette.stops, light.stops)
        assertEquals(Color(0xFF075985), light.startRole)
        assertEquals(Color(0xFF0369A1), light.midRole)
        assertEquals(Color(0xFF0E7490), light.endRole)
        assertEquals(Color(0xFF0E7490), light.glow)
        assertTrue(Color(0xFF67E8F9) !in palette.stops)
        // Unknown and removed-Midnight values land on Deep Ocean.
        assertEquals(palette, NovaColors.accentPalette("bogus"))
        assertEquals(palette, NovaColors.accentPalette("midnight"))
        NovaColors.applyAccent("deepocean")
        assertEquals(palette.stops, NovaColors.accentColors)
        assertEquals(palette.glow, NovaColors.auroraGlowColor)
    }

    @Test
    fun indigoKeepsSignatureTrio() {
        assertEquals(
            listOf(Color(0xFF8B5CF6), Color(0xFFEC4899), Color(0xFF22D3EE)),
            NovaColors.accentTrio("indigo"),
        )
    }

    @Test
    fun everyAccentHasDistinctVisibleStops() {
        val trios = AppSettings.ACCENTS.map { NovaColors.accentTrio(it) }
        assertEquals(trios.size, trios.distinct().size)
        trios.drop(1).forEach { assertNotEquals(trios[0], it) }
    }

    @Test
    fun applyAccentDrivesHighlightTokensOnly() {
        NovaColors.applyTheme("indigo", "Emerald")
        val cardBefore = NovaColors.InkCard
        val backdropBefore = NovaColors.backdropGradient
        NovaColors.applyAccent("amber")
        assertEquals(NovaColors.accentTrio("amber"), NovaColors.accentColors)
        assertEquals(Color(0xFFF59E0B), NovaColors.Violet)
        assertEquals(Color(0xFFF97316), NovaColors.Magenta)
        assertEquals(Color(0xFFEF4444), NovaColors.Cyan)
        // Surfaces/mood stay Emerald: accent never resets the pack.
        assertEquals(cardBefore, NovaColors.InkCard)
        assertEquals(backdropBefore, NovaColors.backdropGradient)
        assertEquals(Color(0xFF0A2018), NovaColors.InkCard)
    }

    @Test
    fun applyPackDrivesSurfacesOnly() {
        NovaColors.applyTheme("amber", "Nova")
        val highlightsBefore = NovaColors.accentColors
        NovaColors.applyPack("Crimson")
        // Highlights stay amber; surfaces/borders become Crimson.
        assertEquals(highlightsBefore, NovaColors.accentColors)
        assertEquals(Color(0xFF221016), NovaColors.InkCard)
        assertEquals(Color(0xFF5A2E3E), NovaColors.packOutline)
        assertEquals(Color(0xFFE11D48), NovaColors.packMood[0])
    }

    @Test
    fun accentAndPackCombineIndependently() {
        // Approved example shape: Emerald surfaces + amber highlights,
        // Ocean surfaces + rose highlights, Mono surfaces + teal.
        NovaColors.applyTheme("amber", "Emerald")
        assertEquals(NovaColors.accentTrio("amber"), NovaColors.accentColors)
        assertEquals(Color(0xFF0A2018), NovaColors.InkCard)
        NovaColors.applyTheme("rose", "Ocean")
        assertEquals(NovaColors.accentTrio("rose"), NovaColors.accentColors)
        assertEquals(Color(0xFF0A1B2E), NovaColors.InkCard)
        NovaColors.applyTheme("teal", "Mono")
        assertEquals(NovaColors.accentTrio("teal"), NovaColors.accentColors)
        assertEquals(Color(0xFF161616), NovaColors.InkCard)
    }

    @Test
    fun everyPackHasDistinctSurfacesAndCrimsonExists() {
        assertTrue("Crimson" in AppSettings.THEME_PACKS)
        val cards = AppSettings.THEME_PACKS.map { NovaColors.packPalette(it).card }
        assertEquals(cards.size, cards.distinct().size)
        val backdrops = AppSettings.THEME_PACKS.map { NovaColors.packPalette(it).backdropTop }
        assertEquals(backdrops.size, backdrops.distinct().size)
    }

    @Test
    fun novaDefaultPaletteIsExactCurrentLook() {
        val nova = NovaColors.packPalette("Nova")
        assertEquals(Color(0xFF05050A), nova.ink)
        assertEquals(Color(0xFF0B0B16), nova.raised)
        assertEquals(Color(0xFF12121F), nova.card)
        assertEquals(Color(0xFF1A1A2B), nova.cardSoft)
        assertEquals(Color(0xFF222238), nova.highest)
        assertEquals(Color(0xFF3A3A52), nova.outline)
        assertEquals(Color(0xFF262640), nova.outlineVariant)
        // Unknown/stored-legacy pack names fall back to Nova surfaces,
        // never crash or blank the app.
        assertEquals(nova, NovaColors.packPalette("LegacyPack"))
    }

    @Test
    fun nebulaDefaultAndStoredChoicesPreserved() {
        // Defaults: Nebula Silk design, Nova pack, Deep Ocean Glow.
        val defaults = AppSettings()
        assertEquals("Nebula Silk", defaults.designTheme)
        assertEquals("Nova", defaults.themePack)
        assertEquals("deepocean", defaults.accent)
        // Legacy-decode sentinel (see Models.kt): missing
        // schemaVersion in old JSON decodes as 2 so the
        // migration fires; Store writes explicit 4.
        assertEquals(2, defaults.schemaVersion)
    }

    @Test
    fun verticalTickGradientFollowsThemeAccent() {
        // v1.2.166: every vertical section tick (Facts, Tune
        // recommendations, Cast, Director, SectionHeader) reads
        // this one token, so they are the same colour by
        // construction and change with the theme accent.
        NovaColors.applyTheme("indigo", "Nova")
        val indigoTick = NovaColors.accentGradientVertical
        // Unchanged theme: same brush instance (perf guard, no
        // app-wide invalidation on every UiState tick).
        NovaColors.applyTheme("indigo", "Nova")
        assertSame(indigoTick, NovaColors.accentGradientVertical)
        NovaColors.applyAccent("amber")
        assertNotSame(indigoTick, NovaColors.accentGradientVertical)
        assertEquals(NovaColors.accentTrio("amber"), NovaColors.accentColors)
        NovaColors.applyAccent("teal")
        assertEquals(NovaColors.accentTrio("teal"), NovaColors.accentColors)
    }

    @Test
    fun accentPrimaryColorsAreFixedNotCircular() {
        NovaColors.applyAccent("amber")
        assertEquals(Color(0xFF8B5CF6), accentColor("violet"))
        assertEquals(Color(0xFFEC4899), accentColor("rose"))
        assertEquals(Color(0xFF2DD4BF), accentColor("teal"))
    }
}

package com.neo.novastream

import androidx.compose.ui.graphics.Color
import com.neo.novastream.data.AppSettings
import com.neo.novastream.ui.NovaColors
import com.neo.novastream.ui.accentColor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AccentColorTest {

    @After
    fun restoreSignature() {
        NovaColors.applyPack("Nova")
    }

    @Test
    fun indigoKeepsSignatureTrio() {
        assertEquals(
            listOf(Color(0xFF8B5CF6), Color(0xFFEC4899), Color(0xFF22D3EE)),
            NovaColors.accentTrio("indigo"),
        )
    }

    @Test
    fun everyAccentHasDistinctVisibleTrio() {
        val trios = AppSettings.ACCENTS.map { NovaColors.accentTrio(it) }
        assertEquals(trios.size, trios.distinct().size)
        // Every non-default accent must differ from the signature
        // gradient buttons/chips/glows actually draw with.
        trios.drop(1).forEach { assertNotEquals(trios[0], it) }
    }

    @Test
    fun applyAccentDrivesNovaTokens() {
        NovaColors.applyAccent("amber")
        assertEquals(NovaColors.accentTrio("amber"), NovaColors.accentColors)
        assertEquals(Color(0xFFF59E0B), NovaColors.Violet)
        assertEquals(Color(0xFFF97316), NovaColors.Magenta)
        assertEquals(Color(0xFFEF4444), NovaColors.Cyan)
        assertEquals(Color(0xFFEF4444), NovaColors.auroraGlowColor)
    }

    @Test
    fun accentWinsWithDefaultPackPackWinsWhenPicked() {
        // Accent tap resets pack to Nova -> accent trio is live.
        assertEquals(
            NovaColors.accentTrio("teal"),
            NovaColors.trioFor("teal", "Nova"),
        )
        // Non-default pack picked last -> pack trio is live.
        assertEquals(
            NovaColors.packTrio("Sunset"),
            NovaColors.trioFor("teal", "Sunset"),
        )
    }

    @Test
    fun accentPrimaryColorsAreFixedNotCircular() {
        NovaColors.applyAccent("amber")
        assertEquals(Color(0xFF8B5CF6), accentColor("violet"))
        assertEquals(Color(0xFFEC4899), accentColor("rose"))
        assertEquals(Color(0xFF2DD4BF), accentColor("teal"))
    }
}

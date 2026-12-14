package com.neo.novastream

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import com.neo.novastream.ui.NovaColors
import org.junit.Assert.assertEquals
import org.junit.Test

class DynamicColorTest {

    @Test
    fun dynamicSchemeDrivesAccents() {
        val scheme = darkColorScheme(
            primary = Color(0xFF112233),
            tertiary = Color(0xFF445566),
            secondary = Color(0xFF778899),
        )
        NovaColors.applyDynamic(scheme, dark = true)
        assertEquals(
            listOf(Color(0xFF112233), Color(0xFF445566), Color(0xFF778899)),
            NovaColors.accentColors,
        )
        assertEquals(Color(0xFF112233), NovaColors.Violet)
        assertEquals(Color(0xFF445566), NovaColors.Magenta)
        assertEquals(Color(0xFF778899), NovaColors.Cyan)
    }

    @Test
    fun themePackDoesNotTouchDynamicHighlights() {
        // Independent axes: pack = surfaces, dynamic = highlights.
        NovaColors.applyDynamic(
            darkColorScheme(primary = Color.Red, tertiary = Color.Green, secondary = Color.Blue),
            dark = false,
        )
        NovaColors.applyPack("Emerald")
        assertEquals(Color.Red, NovaColors.Violet)
        assertEquals(Color.Green, NovaColors.Magenta)
        assertEquals(Color.Blue, NovaColors.Cyan)
        assertEquals(Color(0xFF0A2018), NovaColors.InkCard)
        // Picking an accent replaces dynamic highlights only.
        NovaColors.applyAccent("indigo")
        assertEquals(Color(0xFF8B5CF6), NovaColors.Violet)
        assertEquals(Color(0xFFEC4899), NovaColors.Magenta)
        assertEquals(Color(0xFF22D3EE), NovaColors.Cyan)
        assertEquals(Color(0xFF0A2018), NovaColors.InkCard)
        NovaColors.applyTheme("indigo", "Nova")
    }
}

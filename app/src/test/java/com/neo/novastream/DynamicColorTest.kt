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
    fun themePackRestoresAccentsAfterDynamic() {
        NovaColors.applyDynamic(
            darkColorScheme(primary = Color.Red, tertiary = Color.Green, secondary = Color.Blue),
            dark = false,
        )
        NovaColors.applyPack("Nova")
        assertEquals(Color(0xFF8B5CF6), NovaColors.Violet)
        assertEquals(Color(0xFFEC4899), NovaColors.Magenta)
        assertEquals(Color(0xFF22D3EE), NovaColors.Cyan)
    }
}

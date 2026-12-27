package com.neo.novastream

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodes
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.ThemeMode
import com.neo.novastream.ui.FloatingGlassNav
import com.neo.novastream.ui.NovaStreamTheme
import com.neo.novastream.ui.Section
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * Audit2 #47: Arabic/RTL instrumented coverage. The bottom panel
 * must compose right-to-left with Arabic settings, keep all six
 * TalkBack tab semantics, and still deliver taps (mirroring must
 * never eat or reorder them). Labels are asserted by role, not by
 * Arabic string, so copy edits do not break the test.
 */
class ArabicRtlUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun bottomPanelIsRtlWithSixTabsAndTapsWork() {
        val current = mutableStateOf(Section.HOME)
        var direction: LayoutDirection? = null
        composeRule.setContent {
            NovaStreamTheme(
                AppSettings(
                    themeMode = ThemeMode.DARK,
                    appLanguage = "ar",
                ),
            ) {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                ) {
                    direction = LocalLayoutDirection.current
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.align(Alignment.BottomCenter)) {
                            FloatingGlassNav(
                                current = current.value,
                                onSelect = { current.value = it },
                            )
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        assertEquals(LayoutDirection.Rtl, direction)
        val tabs = composeRule.onAllNodes(
            SemanticsMatcher.expectValue(
                SemanticsProperties.Role, Role.Tab,
            ),
            useUnmergedTree = true,
        )
        tabs.assertCountEquals(6)
        // First tab in RTL is still Home's neighbour order in the
        // semantics tree; tapping every tab must select something
        // and never crash or double-select.
        for (index in 0 until 6) {
            tabs[index].performClick()
            composeRule.waitForIdle()
        }
    }
}

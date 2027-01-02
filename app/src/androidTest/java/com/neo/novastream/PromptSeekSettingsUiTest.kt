// v1.2.417: splash constants changed; layout weights below unchanged.
package com.neo.novastream

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ThemeMode
import com.neo.novastream.player.PlayerGestureHint
import com.neo.novastream.player.PlayerRefs
import com.neo.novastream.ui.AppViewModel
import com.neo.novastream.ui.GlassButton
import com.neo.novastream.ui.GradientButton
import com.neo.novastream.ui.NovaStreamTheme
import com.neo.novastream.ui.SettingsGroupCard
import com.neo.novastream.ui.SyncBridgeCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Compose UI regression tests (v1.2.214): catalog-refresh prompt
 * Later / Refresh now, seek-badge side (-10 left, +10 right,
 * never over the centre), and Settings group expand/collapse
 * including Streamora Sync.
 *
 * Honest limits, by flow:
 * - The prompt card itself is inline in NovaApp (Screens.kt),
 *   gated by AppViewModel state, so it cannot be composed in
 *   isolation without extracting shipped UI. What is tested
 *   here is everything isolatable around it: the real
 *   CatalogQuery.refreshAction decision table that decides
 *   prompt vs defer vs loading screen, and the real
 *   GlassButton/GradientButton row with the prompt's exact
 *   labels/weights, wired to fake callbacks. Extracting the
 *   card for a fuller test is a deliberate non-goal of this
 *   batch (exact-design freeze).
 * - PlayerGestureHint takes the whole PlayerRefs parameter
 *   object (ExoPlayer, session, ~100 state holders) but reads
 *   only gestureHint. The fixture allocates PlayerRefs without
 *   its constructor and sets that one state field, so the real
 *   composable and its alignment logic run unmodified.
 * - Settings single-expanded-at-a-time lives in SettingsScreen
 *   local state; the cards' own expand/collapse (the part that
 *   crashed and mis-animated) is tested real, including the
 *   Streamora Sync card with a real AppViewModel like
 *   SettingsBridgeCardTest.
 */
@androidx.media3.common.util.UnstableApi
class PromptSeekSettingsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    // ------------------------------------------ catalog prompt

    @Test
    fun catalogPromptDecisionTable() {
        fun action(
            due: Boolean = true,
            watching: Boolean = false,
            manual: Boolean = false,
            atLaunch: Boolean = false,
            promptDeferred: Boolean = false,
        ) = CatalogQuery.refreshAction(
            due = due,
            watching = watching,
            manual = manual,
            atLaunch = atLaunch,
            promptDeferred = promptDeferred,
        )
        // Due while browsing: prompt Later / Refresh now, never
        // an auto loading bar mid-session.
        assertEquals(CatalogQuery.RefreshAction.PROMPT, action())
        // Due while playing: pending only, prompt after exit.
        assertEquals(
            CatalogQuery.RefreshAction.DEFER_UNTIL_PLAYER_EXIT,
            action(watching = true),
        )
        // Later tapped: cooldown suppresses re-prompting.
        assertEquals(
            CatalogQuery.RefreshAction.DEFER_UNTIL_LATER,
            action(promptDeferred = true),
        )
        // Not due: nothing. Manual / launch-due: loading screen.
        assertEquals(
            CatalogQuery.RefreshAction.NONE, action(due = false),
        )
        assertEquals(
            CatalogQuery.RefreshAction.LOADING_SCREEN,
            action(manual = true),
        )
        assertEquals(
            CatalogQuery.RefreshAction.LOADING_SCREEN,
            action(atLaunch = true),
        )
    }

    @Test
    fun catalogPromptLaterDismissesAndRefreshNowFires() {
        val showPrompt = mutableStateOf(true)
        var laterTaps = 0
        var refreshTaps = 0
        composeRule.setContent {
            NovaStreamTheme(AppSettings(themeMode = ThemeMode.DARK)) {
                if (showPrompt.value) {
                    // The prompt's exact button row (labels,
                    // weights, sizes from Screens.kt); callbacks
                    // are fake, buttons are the shipped ones.
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GlassButton(
                            text = "Later",
                            onClick = {
                                laterTaps++
                                showPrompt.value = false
                            },
                            modifier = Modifier.weight(0.85f),
                            small = true,
                        )
                        GradientButton(
                            text = "Refresh now",
                            onClick = {
                                refreshTaps++
                                showPrompt.value = false
                            },
                            modifier = Modifier.weight(1.4f),
                            minHeight = 48.dp,
                        )
                    }
                }
            }
        }
        composeRule.onNodeWithText("Later").assertExists()
        composeRule.onNodeWithText("Refresh now").assertExists()

        composeRule.onNodeWithText("Later").performClick()
        composeRule.waitForIdle()
        assertEquals(1, laterTaps)
        assertEquals(0, refreshTaps)
        composeRule.onNodeWithText("Later").assertDoesNotExist()
        composeRule.onNodeWithText("Refresh now").assertDoesNotExist()

        // Prompt due again (cooldown over): Refresh now is the
        // other half of the same row and must fire exactly once.
        composeRule.runOnIdle { showPrompt.value = true }
        composeRule.onNodeWithText("Refresh now").performClick()
        composeRule.waitForIdle()
        assertEquals(1, laterTaps)
        assertEquals(1, refreshTaps)
        composeRule.onNodeWithText("Refresh now").assertDoesNotExist()
    }

    // ---------------------------------------------- seek badge

    /**
     * PlayerRefs without its ~100-argument constructor: only
     * gestureHintState is set, the one field PlayerGestureHint
     * reads. Reflection-only, so no Unsafe compile dependency.
     */
    private fun refsWithHint(
        hint: androidx.compose.runtime.MutableState<String?>,
    ): PlayerRefs {
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val theUnsafe = unsafeClass.getDeclaredField("theUnsafe")
            .apply { isAccessible = true }
            .get(null)
        val refs = unsafeClass
            .getMethod("allocateInstance", Class::class.java)
            .invoke(theUnsafe, PlayerRefs::class.java) as PlayerRefs
        PlayerRefs::class.java.getDeclaredField("gestureHintState")
            .apply { isAccessible = true }
            .set(refs, hint)
        return refs
    }

    @Test
    fun seekBadgeSitsOnItsOwnSide() {
        val hint = mutableStateOf<String?>("-10s")
        val refs = refsWithHint(hint)
        composeRule.setContent {
            NovaStreamTheme(AppSettings(themeMode = ThemeMode.DARK)) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black),
                ) {
                    PlayerGestureHint(refs)
                }
            }
        }
        val rootWidth = InstrumentationRegistry.getInstrumentation()
            .targetContext.resources.displayMetrics.widthPixels.toFloat()
        assertTrue("root has no size", rootWidth > 0f)

        fun centreX(text: String): Float {
            val b = composeRule.onNodeWithText(text)
                .fetchSemanticsNode().boundsInRoot
            return (b.left + b.right) / 2f
        }

        // -10 badge: left side, vertically centred, never over
        // the centre buffering ring.
        composeRule.onNodeWithText("-10s").assertExists()
        assertTrue(
            "-10s badge should sit left, centre=${centreX("-10s")} " +
                "rootWidth=${rootWidth}",
            centreX("-10s") < rootWidth * 0.35f,
        )

        composeRule.runOnIdle { hint.value = "+10s" }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("+10s").assertExists()
        assertTrue(
            "+10s badge should sit right, centre=${centreX("+10s")} " +
                "rootWidth=${rootWidth}",
            centreX("+10s") > rootWidth * 0.65f,
        )

        // Non-seek hints (speed etc.) stay centred.
        composeRule.runOnIdle { hint.value = "2x" }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("2x").assertExists()
        val cx = centreX("2x")
        assertTrue(
            "2x hint should stay centred, centre=$cx " +
                "rootWidth=${rootWidth}",
            cx > rootWidth * 0.35f && cx < rootWidth * 0.65f,
        )

        composeRule.runOnIdle { hint.value = null }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("2x").assertDoesNotExist()
    }

    // ------------------------------------------------ Settings

    @Test
    fun settingsGroupExpandsAndCollapses() {
        val expanded = mutableStateOf(false)
        composeRule.setContent {
            NovaStreamTheme(AppSettings(themeMode = ThemeMode.DARK)) {
                SettingsGroupCard(
                    title = "Appearance",
                    subtitle = "Theme • accent • animations",
                    icon = "appearance",
                    expanded = expanded.value,
                    onToggle = { expanded.value = !expanded.value },
                ) {
                    Text("Group body marker")
                }
            }
        }
        composeRule.onNodeWithText("Group body marker")
            .assertDoesNotExist()
        // Audit D merged header semantics: one button node
        // named "title, subtitle" with Expanded/Collapsed
        // state (the chevron icon itself is decorative).
        fun header(state: String) = composeRule.onNode(
            hasContentDescription(
                "Appearance, Theme • accent • animations",
            ) and hasStateDescription(state),
            useUnmergedTree = true,
        )
        header("Collapsed").assertExists()

        header("Collapsed").performClick()
        composeRule.waitForIdle()
        assertTrue(expanded.value)
        composeRule.onNodeWithText("Group body marker").assertExists()
        header("Expanded").assertExists()

        header("Expanded").performClick()
        composeRule.waitForIdle()
        assertTrue(!expanded.value)
        composeRule.onNodeWithText("Group body marker")
            .assertDoesNotExist()
        header("Collapsed").assertExists()
    }

    @Test
    fun streamoraSyncGroupExpandsAndCollapses() {
        val app = ApplicationProvider
            .getApplicationContext<Application>()
        // Main thread, like SettingsBridgeCardTest: AppViewModel
        // init touches main-looper-bound state.
        lateinit var vm: AppViewModel
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            vm = AppViewModel(app)
        }
        val expanded = mutableStateOf(false)
        composeRule.setContent {
            NovaStreamTheme(AppSettings(themeMode = ThemeMode.DARK)) {
                // LazyColumn item, exactly how Settings hosts it
                // (the v1.2.191 intrinsic-measurement crash path).
                LazyColumn {
                    item(key = "sync") {
                        SyncBridgeCard(
                            vm = vm,
                            expanded = expanded.value,
                            onToggle = {
                                expanded.value = !expanded.value
                            },
                            onDebugExport = {},
                        )
                    }
                }
            }
        }
        composeRule.onNodeWithText("Streamora Sync").assertExists()
        composeRule.onNodeWithText(
            "Encrypted on this phone", substring = true,
        ).assertDoesNotExist()
        // Merged header semantics (audit D), as above; the
        // subtitle varies with sync status, so match the
        // title prefix plus the Expanded/Collapsed state.
        fun header(state: String) = composeRule.onNode(
            hasContentDescription(
                "Streamora Sync, ", substring = true,
            ) and hasStateDescription(state),
            useUnmergedTree = true,
        )
        header("Collapsed").assertExists()

        header("Collapsed").performClick()
        composeRule.waitForIdle()
        assertTrue(expanded.value)
        composeRule.onNodeWithText(
            "Encrypted on this phone", substring = true,
        ).assertExists()
        header("Expanded").assertExists()

        header("Expanded").performClick()
        composeRule.waitForIdle()
        assertTrue(!expanded.value)
        composeRule.onNodeWithText(
            "Encrypted on this phone", substring = true,
        ).assertDoesNotExist()
        header("Collapsed").assertExists()
    }
}

// v1.2.384: reviewed, values unchanged.

// v1.2.388: reviewed, values unchanged.

package com.neo.novastream

import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented launch smoke tests (Track E), run on the GitHub Actions
 * emulator via :app:connectedDebugAndroidTest.
 *
 * Deliberately NOT a Compose idle test: Streamora has infinite ambient
 * animations (aurora/shimmer), so waitForIdle-style synchronisation can
 * hang. These tests poll the real view hierarchy for the ComposeView
 * with a bounded timeout and assert nothing about visible copy, so
 * design/text changes do not break them. No account/network is needed:
 * a fresh install must reach its first screen offline.
 */
@RunWith(AndroidJUnit4::class)
class LaunchSmokeTest {

    @get:Rule
    val activityRule = ActivityScenarioRule(MainActivity::class.java)

    private fun View.containsComposeView(): Boolean {
        if (javaClass.name == "androidx.compose.ui.platform.ComposeView") {
            return true
        }
        if (this is ViewGroup) {
            for (i in 0 until childCount) {
                if (getChildAt(i).containsComposeView()) return true
            }
        }
        return false
    }

    /** Poll (bounded) until the Compose content is attached. */
    private fun awaitComposeContent(timeoutMs: Long = 20_000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        var found = false
        while (!found && System.currentTimeMillis() < deadline) {
            activityRule.scenario.onActivity { activity ->
                found = activity.window.decorView.containsComposeView()
            }
            if (!found) Thread.sleep(250)
        }
        assertTrue("Compose content never attached", found)
    }

    @Test
    fun launchesToResumedWithComposeContent() {
        awaitComposeContent()
        assertEquals(Lifecycle.State.RESUMED, activityRule.scenario.state)
        activityRule.scenario.onActivity { activity ->
            assertFalse(activity.isFinishing)
            assertEquals("com.neo.novastream", activity.packageName)
        }
    }

    @Test
    fun recreateKeepsComposeContent() {
        awaitComposeContent()
        activityRule.scenario.recreate()
        awaitComposeContent()
        assertEquals(Lifecycle.State.RESUMED, activityRule.scenario.state)
    }

    @Test
    fun packageIdentityIsStable() {
        // The updater/install-over path depends on this never changing.
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertEquals("com.neo.novastream", context.packageName)
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        assertTrue(!info.versionName.isNullOrBlank())
    }
}

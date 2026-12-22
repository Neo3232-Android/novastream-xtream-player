package com.neo.novastream.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Seeded critical journeys for the Baseline/Startup Profile.
 *
 * The nonMinifiedRelease-only BaselineSeedActivity writes a fake
 * profile/catalog/Home snapshot/caches (no server, credentials or
 * network), so these journeys profile the real logged-in Home,
 * poster grids, title detail, series episodes and search — not
 * the login form. Seeding happens outside collect(); the seed
 * classes are filtered out of the generated profile. Waits are
 * object-based (ambient animation means the UI may never report
 * idle); a missing fake title fails loudly instead of silently
 * profiling the wrong screen.
 *
 * v1.2.223 regeneration journey: Home, Live, Movies and Series
 * fast flings, movie detail, player entry (seeded local direct
 * URL, entry/error paths only — no real stream), series
 * episodes, Search and Settings, so current module-split code
 * paths are in the profile instead of the stale 2026-12-18 set.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun startup() {
        seed()
        baselineProfileRule.collect(
            packageName = PACKAGE,
            includeInStartupProfile = true,
            filterPredicate = { !it.contains("baseline/BaselineSeed") },
        ) {
            // collect() iterates: reset navigation each pass so a
            // later pass does not resume inside detail/player.
            device.executeShellCommand("am force-stop $PACKAGE")
            pressHome()
            startActivityAndWait()
            waitForHome()
            scrollDown()
            scrollDown()
        }
    }

    @Test
    fun criticalJourney() {
        seed()
        baselineProfileRule.collect(
            packageName = PACKAGE,
            includeInStartupProfile = false,
            filterPredicate = { !it.contains("baseline/BaselineSeed") },
        ) {
            // collect() iterates: reset navigation each pass so a
            // later pass does not resume inside detail/player.
            device.executeShellCommand("am force-stop $PACKAGE")
            pressHome()
            startActivityAndWait()
            // Saved navigation can restore detail/player on a
            // later collect() pass; back out to the bottom panel.
            repeat(6) {
                if (device.findObject(By.desc("Live")) != null) {
                    return@repeat
                }
                device.pressBack()
                Thread.sleep(800L)
            }
            tapDesc("Home")
            waitForHome()
            flingDown()
            flingDown()
            scrollDown()
            tapDesc("Live")
            waitForText("Baseline Channel")
            flingDown()
            flingDown()
            flingDown()
            scrollDown()
            tapDesc("Series")
            waitForText("Baseline Series")
            flingDown()
            flingDown()
            waitForText("Baseline Series")
            tapText("Baseline Series")
            waitForTextScrolling("Baseline Episode")
            scrollDown()
            flingDown()
            device.pressBack()
            waitForText("Baseline Series")
            tapDesc("Movies")
            waitForText("Baseline Movie")
            flingDown()
            flingDown()
            flingDown()
            waitForText("Baseline Movie")
            tapText("Baseline Movie")
            waitForText("Baseline Movie")
            scrollDown()
            scrollDown()
            // Player entry last among detail paths: seeded local
            // direct URL, entry/error composition only.
            device.pressBack()
            waitForText("Baseline Movie")
            tapText("Baseline Movie")
            waitForText("Baseline Movie")
            tapExactText("Play")
            Thread.sleep(3_000L)
            device.findObject(By.text("Got it"))?.click()
            device.pressBack()
            Thread.sleep(1_000L)
            if (device.findObject(By.textContains("Baseline Movie")) == null) {
                device.pressBack()
            }
            waitForText("Baseline Movie")
            device.pressBack()
            waitForText("Baseline Movie")
            tapDesc("Search")
            waitForText("Titles, channels, actors")
            val field = device.wait(
                Until.findObject(By.clazz("android.widget.EditText")),
                TIMEOUT_MS,
            )
            assertNotNull("search field not found", field)
            field.click()
            field.text = "Baseline Movie 001"
            waitForText("Baseline Movie 001")
            scrollDown()
            tapDesc("Settings")
            waitForText("Appearance")
            scrollDown()
            flingDown()
            scrollDown()
        }
    }

    private fun seed() {
        val device = UiDevice.getInstance(
            InstrumentationRegistry.getInstrumentation(),
        )
        device.executeShellCommand("am force-stop $PACKAGE")
        val startOut = device.executeShellCommand(
            "am start -W -n $PACKAGE/" +
                "com.neo.novastream.baseline.BaselineSeedActivity",
        )
        val seeded = device.wait(
            Until.findObject(By.text("SEEDED")),
            SEED_TIMEOUT_MS,
        )
        if (seeded == null) {
            val error = device.findObject(By.textContains("SEED-ERROR"))
            val top = device.executeShellCommand(
                "dumpsys activity top | head -40",
            )
            throw AssertionError(
                "baseline seed did not finish; am start: $startOut; " +
                    "seed error: ${error?.text}; top: $top",
            )
        }
        device.executeShellCommand("am force-stop $PACKAGE")
    }

    private fun MacrobenchmarkScope.waitForText(
        text: String,
    ): UiObject2 {
        val obj = device.wait(
            Until.findObject(By.textContains(text)),
            TIMEOUT_MS,
        )
        if (obj == null) {
            val out = java.io.ByteArrayOutputStream()
            runCatching { device.dumpWindowHierarchy(out) }
            throw AssertionError(
                "expected text not found: $text; hierarchy: " +
                    out.toString().take(6000),
            )
        }
        return obj
    }

    /** Home hero may feature a series/channel; any seeded title
     *  proves the logged-in Home painted. Scrolls if rows are
     *  below the fold (lazy items are not in the hierarchy). */
    private fun MacrobenchmarkScope.waitForHome() {
        repeat(4) {
            val found = device.wait(
                Until.findObject(By.textContains("Baseline ")),
                8_000L,
            )
            if (found != null) return
            scrollDown()
        }
        throw AssertionError("seeded Home did not paint")
    }

    private fun MacrobenchmarkScope.waitForTextScrolling(
        text: String,
    ) {
        repeat(10) {
            val found = device.wait(
                Until.findObject(By.textContains(text)),
                6_000L,
            )
            if (found != null) return
            scrollDown()
        }
        val out = java.io.ByteArrayOutputStream()
        runCatching { device.dumpWindowHierarchy(out) }
        throw AssertionError(
            "expected text not found: $text; hierarchy: " +
                out.toString().take(9000),
        )
    }

    private fun MacrobenchmarkScope.tapText(text: String) {
        waitForText(text).click()
    }

    private fun MacrobenchmarkScope.tapDesc(desc: String) {
        var obj = device.wait(
            Until.findObject(By.desc(desc)),
            TIMEOUT_MS,
        )
        if (obj == null) {
            // Detail/player back can land on a screen without the
            // bottom panel; one back should restore browsing.
            device.pressBack()
            obj = device.wait(
                Until.findObject(By.desc(desc)),
                TIMEOUT_MS,
            )
        }
        if (obj == null) {
            val out = java.io.ByteArrayOutputStream()
            runCatching { device.dumpWindowHierarchy(out) }
            throw AssertionError(
                "expected nav item not found: $desc; hierarchy: " +
                    out.toString().take(6000),
            )
        }
        obj.click()
    }

    private fun MacrobenchmarkScope.tapExactText(text: String) {
        val obj = device.wait(
            Until.findObject(By.text(text)),
            TIMEOUT_MS,
        )
        assertNotNull("expected exact text not found: $text", obj)
        obj.click()
    }

    /** Fast fling: few steps, long travel — profiles the
     *  entering-card Animation v2 + poster decode path at speed. */
    private fun MacrobenchmarkScope.flingDown() {
        device.swipe(
            device.displayWidth / 2,
            (device.displayHeight * 0.80).toInt(),
            device.displayWidth / 2,
            (device.displayHeight * 0.20).toInt(),
            8,
        )
    }

    private fun MacrobenchmarkScope.flingUp() {
        device.swipe(
            device.displayWidth / 2,
            (device.displayHeight * 0.15).toInt(),
            device.displayWidth / 2,
            (device.displayHeight * 0.85).toInt(),
            5,
        )
    }

    private fun MacrobenchmarkScope.scrollDown() {
        device.swipe(
            device.displayWidth / 2,
            (device.displayHeight * 0.78).toInt(),
            device.displayWidth / 2,
            (device.displayHeight * 0.28).toInt(),
            10,
        )
    }

    private companion object {
        const val PACKAGE = "com.neo.novastream"
        const val TIMEOUT_MS = 20_000L
        const val SEED_TIMEOUT_MS = 60_000L
    }
}

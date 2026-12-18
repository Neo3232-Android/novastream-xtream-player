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
 * profiling the wrong screen. Play is never tapped.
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
            pressHome()
            startActivityAndWait()
            waitForHome()
            scrollDown()
            scrollDown()
            device.swipe(
                (device.displayWidth * 0.82).toInt(),
                device.displayHeight / 2,
                (device.displayWidth * 0.18).toInt(),
                device.displayHeight / 2,
                10,
            )
            tapDesc("Movies")
            waitForText("Baseline Movie")
            scrollDown()
            scrollDown()
            tapText("Baseline Movie")
            waitForText("Baseline Movie")
            scrollDown()
            scrollDown()
            device.pressBack()
            waitForText("Baseline Movie")
            tapDesc("Series")
            waitForText("Baseline Series")
            scrollDown()
            tapText("Baseline Series 0001")
            waitForTextScrolling("Baseline Episode")
            scrollDown()
            device.pressBack()
            waitForText("Baseline Series")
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
        assertNotNull("expected text not found: $text", obj)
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
        repeat(5) {
            val found = device.wait(
                Until.findObject(By.textContains(text)),
                6_000L,
            )
            if (found != null) return
            scrollDown()
        }
        throw AssertionError("expected text not found: $text")
    }

    private fun MacrobenchmarkScope.tapText(text: String) {
        waitForText(text).click()
    }

    private fun MacrobenchmarkScope.tapDesc(desc: String) {
        val obj = device.wait(
            Until.findObject(By.desc(desc)),
            TIMEOUT_MS,
        )
        assertNotNull("expected nav item not found: $desc", obj)
        obj.click()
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

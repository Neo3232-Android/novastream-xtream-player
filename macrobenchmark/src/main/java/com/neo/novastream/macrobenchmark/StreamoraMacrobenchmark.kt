package com.neo.novastream.macrobenchmark

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Macrobenchmarks (v1.2.214): cold startup (with and without
 * the Baseline Profile) and Movies-grid scroll + bottom-panel
 * switching frame timing, targeting com.neo.novastream.
 *
 * Honest limits:
 * - Real numbers need Mohammed's GT 6. CI only assembles this
 *   module (manual macrobenchmark workflow); emulator timings
 *   are meaningless and are never a performance verdict.
 * - benchmarkRelease is the variant for real numbers and needs
 *   a logged-in catalog on the device (app lock off, browsing
 *   section showing). nonMinifiedRelease carries the baseline
 *   seed activity, so the scroll/panel journey can run seeded
 *   with no account, but that variant is not minified: smoke
 *   signal only.
 * - Waits are object-based with bounded timeouts, never
 *   waitForIdle-unbounded: ambient animation means the UI may
 *   never report idle. Play is never tapped; no stream, server
 *   or credential is touched by these journeys.
 *
 * Run on the GT 6 (USB debugging, app installed by the test
 * run itself):
 *   ./gradlew :macrobenchmark:connectedBenchmarkReleaseAndroidTest
 */
@RunWith(AndroidJUnit4::class)
class StreamoraMacrobenchmark {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    /** Cold startup, no AOT compilation: the floor. */
    @Test
    fun startupColdNoCompilation() {
        benchmarkRule.measureRepeated(
            packageName = PACKAGE,
            metrics = listOf(StartupTimingMetric()),
            compilationMode = CompilationMode.None(),
            startupMode = StartupMode.COLD,
            iterations = 5,
            setupBlock = { pressHome() },
        ) {
            startActivityAndWait()
        }
    }

    /**
     * Cold startup with the bundled Baseline Profile applied
     * (library profiles always merge; the generated app profile
     * joins them once committed). Compare against
     * startupColdNoCompilation on the same device/build: the
     * delta is what the profile buys, nothing else.
     */
    @Test
    fun startupColdWithBaselineProfile() {
        benchmarkRule.measureRepeated(
            packageName = PACKAGE,
            metrics = listOf(StartupTimingMetric()),
            compilationMode = CompilationMode.Partial(
                warmupIterations = 3,
                baselineProfileMode =
                    BaselineProfileMode.UseIfAvailable,
            ),
            startupMode = StartupMode.COLD,
            iterations = 5,
            setupBlock = { pressHome() },
        ) {
            startActivityAndWait()
        }
    }

    /**
     * Frame timing for the two felt-smoothness journeys:
     * poster-grid scrolling and rapid bottom-panel switching
     * (Movies -> Series -> Search -> Home -> Movies).
     */
    @Test
    fun scrollAndPanelSwitchFrameTiming() {
        benchmarkRule.measureRepeated(
            packageName = PACKAGE,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.Partial(
                warmupIterations = 1,
                baselineProfileMode =
                    BaselineProfileMode.UseIfAvailable,
            ),
            iterations = 3,
            setupBlock = {
                ensureBrowsingCatalog()
                tapDesc("Movies")
                // Back to the top so every iteration scrolls the
                // same window of posters.
                repeat(3) { scrollDown() }
                device.waitForIdle(IDLE_TIMEOUT_MS)
            },
        ) {
            repeat(4) { scrollUp() }
            repeat(2) { scrollDown() }
            tapDesc("Series")
            device.waitForIdle(IDLE_TIMEOUT_MS)
            repeat(2) { scrollUp() }
            tapDesc("Search")
            device.waitForIdle(IDLE_TIMEOUT_MS)
            tapDesc("Home")
            device.waitForIdle(IDLE_TIMEOUT_MS)
            tapDesc("Movies")
            device.waitForIdle(IDLE_TIMEOUT_MS)
        }
    }

    // ---------------------------------------------------- helpers

    /**
     * Land on a browsing screen with a catalog: already
     * logged in (GT 6 / benchmarkRelease), already seeded, or
     * seed now via the nonMinifiedRelease-only seed activity.
     * Fails loudly with the remedy instead of benchmarking the
     * login form.
     */
    private fun MacrobenchmarkScope.ensureBrowsingCatalog() {
        pressHome()
        startActivityAndWait()
        if (waitDesc("Movies", PANEL_TIMEOUT_MS) != null) return
        if (seedIfAvailable()) {
            device.executeShellCommand("am force-stop $PACKAGE")
            startActivityAndWait()
            if (waitDesc("Movies", PANEL_TIMEOUT_MS) != null) return
        }
        throw AssertionError(
            "No browsing catalog found: log in on the device " +
                "(benchmarkRelease, app lock off) or run the " +
                "nonMinifiedRelease variant so the baseline " +
                "seed activity can provide a fake catalog.",
        )
    }

    private fun seedIfAvailable(): Boolean {
        val device = UiDevice.getInstance(
            InstrumentationRegistry.getInstrumentation(),
        )
        device.executeShellCommand("am force-stop $PACKAGE")
        device.executeShellCommand(
            "am start -W -n $PACKAGE/" +
                "com.neo.novastream.baseline.BaselineSeedActivity",
        )
        return device.wait(
            Until.findObject(By.text("SEEDED")),
            SEED_TIMEOUT_MS,
        ) != null
    }

    private fun MacrobenchmarkScope.waitDesc(
        desc: String,
        timeoutMs: Long,
    ) = device.wait(Until.findObject(By.desc(desc)), timeoutMs)

    private fun MacrobenchmarkScope.tapDesc(desc: String) {
        val obj = waitDesc(desc, PANEL_TIMEOUT_MS)
            ?: throw AssertionError("nav item not found: $desc")
        obj.click()
    }

    private fun MacrobenchmarkScope.scrollUp() {
        device.swipe(
            device.displayWidth / 2,
            (device.displayHeight * 0.78).toInt(),
            device.displayWidth / 2,
            (device.displayHeight * 0.28).toInt(),
            10,
        )
    }

    private fun MacrobenchmarkScope.scrollDown() {
        device.swipe(
            device.displayWidth / 2,
            (device.displayHeight * 0.28).toInt(),
            device.displayWidth / 2,
            (device.displayHeight * 0.78).toInt(),
            10,
        )
    }

    private companion object {
        const val PACKAGE = "com.neo.novastream"
        const val PANEL_TIMEOUT_MS = 20_000L
        const val SEED_TIMEOUT_MS = 45_000L
        const val IDLE_TIMEOUT_MS = 2_000L
    }
}

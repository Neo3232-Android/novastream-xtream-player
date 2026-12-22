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
 * poster grids, title detail, series episodes, player entry,
 * search and Settings — not the login form. Seeding happens
 * outside the profiled app process and seed classes are filtered
 * out of the generated profile.
 *
 * Determinism (2026-12-22, after repeated journey failures):
 * BaselineProfileRule.collect() repeats its block until the
 * profile is stable (default max 15 / stable 3). One giant
 * Home→Live→Series→Movies→player→Search→Settings journey made
 * every repeat depend on saved navigation, back-stack state,
 * the player immersive cling and wherever the previous pass
 * ended. Instead each segment below is its own collect() with
 * its own output prefix, bounded iterations, and a hard reset
 * (pm clear + reseed) at the start of EVERY iteration. Segments
 * end in place — no segment depends on backing out to the
 * bottom panel — so a repeat can never inherit detail/player
 * state. The plugin merges the segment profiles into
 * baseline-prof.txt; only startup() feeds startup-prof.txt.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun startup() = collectSegment(
        prefix = "startup",
        includeInStartupProfile = true,
    ) {
        resetSeedAndLaunch()
        scrollDown()
        scrollDown()
    }

    @Test
    fun homeAndLive() = collectSegment(prefix = "home-live") {
        resetSeedAndLaunch()
        flingDown()
        flingDown()
        tapNav("Live")
        waitForText("All categories")
        waitForText("Baseline Channel")
        flingDown()
        flingDown()
        flingDown()
        scrollDown()
    }

    @Test
    fun moviesGrid() = collectSegment(prefix = "movies") {
        resetSeedAndLaunch()
        tapNav("Movies")
        waitForText("All categories")
        waitForText("Baseline Movie")
        flingDown()
        flingDown()
        flingDown()
        flingDown()
        scrollDown()
    }

    @Test
    fun seriesDetail() = collectSegment(prefix = "series-detail") {
        resetSeedAndLaunch()
        tapNav("Series")
        // "Baseline Series" also appears on Home rows; the
        // category picker proves the Series browse screen.
        waitForText("All categories")
        waitForText("Baseline Series")
        flingDown()
        flingDown()
        // Open one exact seeded series via Search. Browse order
        // is not seed order, and the persisted episode cache is
        // capped at 40 entries (Store.saveSeriesDetailCache), so
        // tapping an arbitrary grid card can open a series whose
        // episodes were never cached — with no network fallback
        // on the seed profile, detail then has no episodes.
        // Series 0001 is inside the seeded cache by construction.
        tapNav("Search")
        waitForText("Titles, channels, actors")
        typeSearch("Baseline Series 0001")
        // Hide the keyboard before tapping: it covers the lower
        // result grid, and a centre tap can land on keys instead
        // of the card. Back with the IME open only hides the IME.
        device.pressBack()
        Thread.sleep(600L)
        // Exact description: the search card's desc is the bare
        // title, while its favourite button desc CONTAINS the
        // title and is big enough to pass the visible-title
        // size filter — a contains match can tap the heart.
        tapExactDesc("Baseline Series 0001")
        // Episode titles render split beside the E badge
        // ("Baseline" / "Episode 1" as separate text nodes), so
        // prove episodes via their watched-toggle description.
        waitForDescScrolling("Mark episode watched")
        scrollDown()
        flingDown()
    }

    @Test
    fun movieDetailAndPlayer() = collectSegment(prefix = "movie-player") {
        resetSeedAndLaunch()
        tapNav("Movies")
        waitForText("All categories")
        waitForText("Baseline Movie")
        tapVisibleSeededTitle("Baseline Movie")
        tapExactText("Play")
        // Player entry/error composition only: the seeded direct
        // URL is a local poster file, so no real stream plays.
        // The system immersive cling ("Got it") may cover the
        // first entry; dismiss it if present, then tap centre so
        // controls compose. End inside the player — the next
        // iteration hard-resets, so no exit path is needed.
        Thread.sleep(3_000L)
        device.findObject(By.text("Got it"))?.click()
        device.click(device.displayWidth / 2, device.displayHeight / 2)
        Thread.sleep(2_000L)
        device.findObject(By.text("Got it"))?.click()
        val playerMarker = device.wait(
            Until.findObject(By.desc("Back")),
            10_000L,
        ) ?: device.findObject(By.textContains("Baseline Movie"))
        if (playerMarker == null) {
            throw AssertionError(
                "player did not compose; hierarchy: " + hierarchy(),
            )
        }
    }

    @Test
    fun search() = collectSegment(prefix = "search") {
        resetSeedAndLaunch()
        tapNav("Search")
        waitForText("Titles, channels, actors")
        typeSearch("Baseline Movie 001")
        device.pressBack()
        Thread.sleep(600L)
        scrollDown()
    }

    @Test
    fun settings() = collectSegment(prefix = "settings") {
        resetSeedAndLaunch()
        tapNav("Settings")
        waitForText("Appearance")
        tapVisibleText("Appearance")
        scrollDown()
        flingDown()
        scrollDown()
    }

    /**
     * Type a search query and wait for a RESULT card, not the
     * field: waitForText(query) matches the EditText itself, so
     * it proves nothing about results painting. Result cards
     * carry the title as content description.
     */
    private fun MacrobenchmarkScope.typeSearch(query: String) {
        val field = device.wait(
            Until.findObject(By.clazz("android.widget.EditText")),
            TIMEOUT_MS,
        )
        assertNotNull("search field not found", field)
        field.click()
        field.text = query
        val result = device.wait(
            Until.findObject(By.descContains(query)),
            TIMEOUT_MS,
        )
        if (result == null) {
            throw AssertionError(
                "search result not found: $query; hierarchy: " +
                    hierarchy(),
            )
        }
    }

    private fun MacrobenchmarkScope.tapExactDesc(desc: String) {
        val obj = device.wait(
            Until.findObject(By.desc(desc)),
            TIMEOUT_MS,
        )
        if (obj == null) {
            throw AssertionError(
                "expected exact description not found: $desc; " +
                    "hierarchy: " + hierarchy(),
            )
        }
        val b = obj.visibleBounds
        device.click(b.centerX(), b.centerY())
        Thread.sleep(800L)
    }

    private fun collectSegment(
        prefix: String,
        includeInStartupProfile: Boolean = false,
        block: MacrobenchmarkScope.() -> Unit,
    ) {
        baselineProfileRule.collect(
            packageName = PACKAGE,
            // Bounded repeats: enough for a stable profile per
            // segment without 15 giant-journey iterations.
            maxIterations = 5,
            stableIterations = 2,
            outputFilePrefix = prefix,
            includeInStartupProfile = includeInStartupProfile,
            filterPredicate = { !it.contains("baseline/BaselineSeed") },
            profileBlock = block,
        )
    }

    /**
     * Hard reset for every collect() iteration: clear all app
     * data (saved navigation, detail key, search state, player
     * state), reseed the deterministic fake catalog, then launch
     * to a clean logged-in Home.
     */
    private fun MacrobenchmarkScope.resetSeedAndLaunch() {
        // Pre-grant the AOSP keyboard's contacts permission.
        // On a fresh emulator its first open otherwise raises a
        // system permission dialog ~5s later (logcat-proven:
        // showSoftInput 18:23:45, GrantPermissionsActivity
        // displayed 18:23:52) that covers search results and
        // eats taps. Granting up front removes the dialog
        // deterministically instead of timing a dismissal.
        device.executeShellCommand(
            "pm grant com.android.inputmethod.latin " +
                "android.permission.READ_CONTACTS",
        )
        device.executeShellCommand("pm clear $PACKAGE")
        seed()
        pressHome()
        startActivityAndWait()
        waitForHome()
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

    private fun MacrobenchmarkScope.hierarchy(): String {
        val out = java.io.ByteArrayOutputStream()
        runCatching { device.dumpWindowHierarchy(out) }
        return out.toString().take(9000)
    }

    private fun MacrobenchmarkScope.waitForText(
        text: String,
    ): UiObject2 {
        val obj = device.wait(
            Until.findObject(By.textContains(text)),
            TIMEOUT_MS,
        )
        if (obj == null) {
            throw AssertionError(
                "expected text not found: $text; hierarchy: " +
                    hierarchy(),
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
        throw AssertionError(
            "seeded Home did not paint; hierarchy: " + hierarchy(),
        )
    }

    /**
     * Tap a bottom-panel item by its content description. The
     * icon object itself may not be the clickable node, so click
     * its centre coordinates (inside the tab's touch target).
     * No back-retry: segments always start from clean Home, so a
     * missing nav item is a real failure with hierarchy proof.
     */
    private fun MacrobenchmarkScope.waitForDescScrolling(
        desc: String,
    ) {
        repeat(10) {
            val found = device.wait(
                Until.findObject(By.descContains(desc)),
                6_000L,
            )
            if (found != null) return
            scrollDown()
        }
        throw AssertionError(
            "expected description not found: $desc; hierarchy: " +
                hierarchy(),
        )
    }

    private fun MacrobenchmarkScope.tapNav(desc: String) {
        val obj = device.wait(
            Until.findObject(By.desc(desc)),
            TIMEOUT_MS,
        )
        if (obj == null) {
            throw AssertionError(
                "expected nav item not found: $desc; hierarchy: " +
                    hierarchy(),
            )
        }
        val bounds = obj.visibleBounds
        device.click(bounds.centerX(), bounds.centerY())
        Thread.sleep(600L)
    }

    /**
     * Tap a fully-visible seeded title. After flings, the first
     * text match can be half off-screen or under the bottom
     * panel; only accept objects fully inside the safe area.
     */
    private fun MacrobenchmarkScope.tapVisibleSeededTitle(
        prefix: String,
    ) {
        repeat(6) {
            val candidate = device
                .findObjects(By.descContains(prefix))
                .firstOrNull { obj ->
                    val b = obj.visibleBounds
                    b.top > device.displayHeight / 10 &&
                        b.bottom < device.displayHeight * 85 / 100 &&
                        b.left >= 0 &&
                        b.right <= device.displayWidth &&
                        b.width() > 100 &&
                        b.height() > 100
                }
            if (candidate != null) {
                val b = candidate.visibleBounds
                device.click(b.centerX(), b.centerY())
                Thread.sleep(800L)
                return
            }
            scrollUp()
        }
        throw AssertionError(
            "no fully-visible seeded title: $prefix; hierarchy: " +
                hierarchy(),
        )
    }

    private fun MacrobenchmarkScope.tapVisibleText(text: String) {
        val obj = device
            .findObjects(By.textContains(text))
            .firstOrNull { candidate ->
                val b = candidate.visibleBounds
                b.top > 0 &&
                    b.bottom < device.displayHeight * 90 / 100
            }
        if (obj == null) {
            throw AssertionError(
                "expected visible text not found: $text; hierarchy: " +
                    hierarchy(),
            )
        }
        val b = obj.visibleBounds
        device.click(b.centerX(), b.centerY())
        Thread.sleep(600L)
    }

    private fun MacrobenchmarkScope.tapExactText(text: String) {
        val obj = device.wait(
            Until.findObject(By.text(text)),
            TIMEOUT_MS,
        )
        if (obj == null) {
            throw AssertionError(
                "expected exact text not found: $text; hierarchy: " +
                    hierarchy(),
            )
        }
        val b = obj.visibleBounds
        device.click(b.centerX(), b.centerY())
    }

    /** Fast fling: few steps, long travel — profiles the
     *  entering-card Animation v2 + poster decode path at speed.
     *  Short settle lets the bounce/decode actually run. */
    private fun MacrobenchmarkScope.flingDown() {
        device.swipe(
            device.displayWidth / 2,
            (device.displayHeight * 0.80).toInt(),
            device.displayWidth / 2,
            (device.displayHeight * 0.20).toInt(),
            8,
        )
        Thread.sleep(450L)
    }

    private fun MacrobenchmarkScope.scrollDown() {
        device.swipe(
            device.displayWidth / 2,
            (device.displayHeight * 0.78).toInt(),
            device.displayWidth / 2,
            (device.displayHeight * 0.28).toInt(),
            10,
        )
        Thread.sleep(350L)
    }

    private fun MacrobenchmarkScope.scrollUp() {
        device.swipe(
            device.displayWidth / 2,
            (device.displayHeight * 0.25).toInt(),
            device.displayWidth / 2,
            (device.displayHeight * 0.80).toInt(),
            10,
        )
        Thread.sleep(350L)
    }

    private companion object {
        const val PACKAGE = "com.neo.novastream"
        const val TIMEOUT_MS = 20_000L
        const val SEED_TIMEOUT_MS = 60_000L
    }
}

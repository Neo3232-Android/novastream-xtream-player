package com.neo.novastream.data

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay

/**
 * Poster-load activity tracker (v1.2.123).
 *
 * Mohammed, after the v1.2.122 ratings prefetch: "Loading posters
 * became slow." The prefetch ran up to 8 IMDb + 6 TMDB requests at
 * once, competing with poster downloads for bandwidth and CPU.
 * Posters are what he is looking at, so they win: the Coil loader
 * reports every image request here, and background rating work
 * yields while any poster is loading (plus a short quiet window
 * after the last one, so a scrolling grid's next posters are not
 * starved by a prefetch burst in the gap between windows).
 */
object PosterLoads {

    /** Image requests currently in flight (posters, backdrops,
     *  logos, cast photos — everything Coil loads). */
    val pending = AtomicInteger(0)

    private val lastActivityMs = AtomicLong(0L)

    /** Quiet window after the last poster finishes before
     *  background rating work may resume. */
    const val QUIET_MS = 700L

    fun onStart() {
        pending.incrementAndGet()
        lastActivityMs.set(System.currentTimeMillis())
    }

    fun onFinish() {
        // Floor at 0: a stray finish (cancel racing success) must
        // never drive the count negative and disable the yield.
        pending.updateAndGet { if (it > 0) it - 1 else 0 }
        lastActivityMs.set(System.currentTimeMillis())
    }

    /** True while posters are loading or just finished: background
     *  work must wait. Pure for unit tests. */
    fun shouldYield(
        nowMs: Long,
        pendingCount: Int = pending.get(),
        lastActivity: Long = lastActivityMs.get(),
    ): Boolean =
        pendingCount > 0 || nowMs - lastActivity < QUIET_MS

    fun shouldYieldNow(): Boolean =
        shouldYield(System.currentTimeMillis())

    fun lastActivityMs(): Long = lastActivityMs.get()
}

/**
 * Scroll/poster settle gate for background work (v1.2.174).
 *
 * v1.2.173 painted Movies/Series instantly from the durable
 * snapshot, but Mohammed then felt scrolling slower for ~2s:
 * snapshot fingerprint/full recompute, the other section's
 * prewarm, rating prefetch and catalog index passes were all
 * competing with the first fling and visible poster decode.
 * Visible posters + scroll now win outright: non-urgent
 * background work waits until scrolling has stopped AND no
 * poster has loaded for [SETTLE_MS]. Urgent work (a tapped
 * section with nothing painted, search/filter the user just
 * asked for) bypasses the gate.
 */
object BackgroundWorkGate {
    const val SETTLE_MS = 2_500L

    private val scrolling = AtomicBoolean(false)
    private val lastScrollActivityMs = AtomicLong(0L)

    fun onScrollingChanged(value: Boolean) {
        scrolling.set(value)
        // Both edges count as activity: the settle window runs
        // from the moment the fling actually ends.
        lastScrollActivityMs.set(System.currentTimeMillis())
    }

    fun isScrolling(): Boolean = scrolling.get()

    /** Tab transition counts as activity: background work waits
     *  for the pill morph + first posters to settle. */
    fun onTransition() {
        lastScrollActivityMs.set(System.currentTimeMillis())
    }

    /** Pure policy for unit tests. */
    fun canRun(
        nowMs: Long,
        scrollingNow: Boolean,
        lastScrollActivityMs: Long,
        posterPending: Int,
        lastPosterActivityMs: Long,
        settleMs: Long = SETTLE_MS,
        urgent: Boolean = false,
    ): Boolean {
        if (urgent) return true
        if (scrollingNow || posterPending > 0) return false
        return nowMs - lastScrollActivityMs >= settleMs &&
            nowMs - lastPosterActivityMs >= settleMs
    }

    fun canRunNow(urgent: Boolean = false): Boolean = canRun(
        nowMs = System.currentTimeMillis(),
        scrollingNow = scrolling.get(),
        lastScrollActivityMs = lastScrollActivityMs.get(),
        posterPending = PosterLoads.pending.get(),
        lastPosterActivityMs = PosterLoads.lastActivityMs(),
        urgent = urgent,
    )

    /** Poll until idle+settled; cancellable, no busy spin. */
    suspend fun awaitIdle(urgent: Boolean = false) {
        while (!canRunNow(urgent)) delay(120)
    }
}

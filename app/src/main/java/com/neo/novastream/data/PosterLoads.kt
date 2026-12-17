package com.neo.novastream.data

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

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
}

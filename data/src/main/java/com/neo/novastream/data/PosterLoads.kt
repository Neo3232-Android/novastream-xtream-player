package com.neo.novastream.data

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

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
        // No gate wake on start (v1.2.219): waiters are already
        // suspended while pending > 0; waking dozens of them
        // per poster start was a coroutine herd mid-fling.
        pending.incrementAndGet()
    }

    /** [memoryCacheHit] finishes do not reset the settle
     *  window: scrolling cached posters is not network/decode
     *  work background tasks must yield to (v1.2.217). */
    fun onFinish(memoryCacheHit: Boolean = false) {
        // Floor at 0: a stray finish (cancel racing success) must
        // never drive the count negative and disable the yield.
        val remaining = pending.updateAndGet {
            if (it > 0) it - 1 else 0
        }
        if (!memoryCacheHit) {
            lastActivityMs.set(System.currentTimeMillis())
        }
        // Wake waiters only when the last poster finishes.
        if (remaining == 0) {
            BackgroundWorkGate.onPosterActivity()
        }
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
    private val playbackActive = AtomicBoolean(false)

    /** Player open: background metadata/prefetch yields so
     *  first-frame buffering gets full bandwidth/CPU. */
    fun onPlaybackActiveChanged(active: Boolean) {
        playbackActive.set(active)
        activityVersion.value += 1
    }
    private val lastScrollActivityMs = AtomicLong(0L)
    // Signal instead of 120ms polling per waiter (v1.2.217):
    // dozens of badge/fallback coroutines each polled during
    // a fling. Waiters suspend on this version and wake once.
    private val activityVersion = MutableStateFlow(0L)

    fun onPosterActivity() {
        activityVersion.value += 1
    }

    fun onScrollingChanged(value: Boolean) {
        scrolling.set(value)
        // Both edges count as activity: the settle window runs
        // from the moment the fling actually ends.
        lastScrollActivityMs.set(System.currentTimeMillis())
        activityVersion.value += 1
    }

    fun isScrolling(): Boolean = scrolling.get()

    /** Tab transition counts as activity: background work waits
     *  for the pill morph + first posters to settle. */
    fun onTransition() {
        lastScrollActivityMs.set(System.currentTimeMillis())
        activityVersion.value += 1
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

    fun canRunNow(urgent: Boolean = false): Boolean =
        !playbackActive.get() && canRun(
        nowMs = System.currentTimeMillis(),
        scrollingNow = scrolling.get(),
        lastScrollActivityMs = lastScrollActivityMs.get(),
        posterPending = PosterLoads.pending.get(),
        lastPosterActivityMs = PosterLoads.lastActivityMs(),
        urgent = urgent,
    )

    /** Suspend until idle+settled; signal-driven, no polling. */
    suspend fun awaitIdle(urgent: Boolean = false) {
        while (!canRunNow(urgent)) {
            val seen = activityVersion.value
            val now = System.currentTimeMillis()
            val remaining = maxOf(
                SETTLE_MS - (now - lastScrollActivityMs.get()),
                SETTLE_MS - (now - PosterLoads.lastActivityMs()),
            )
            if (scrolling.get() || playbackActive.get() ||
                PosterLoads.pending.get() > 0) {
                activityVersion.first { it != seen }
            } else {
                withTimeoutOrNull(remaining.coerceAtLeast(1L)) {
                    activityVersion.first { it != seen }
                }
            }
        }
    }

    /** Wait only for scrolling to stop (visible-art fetches
     *  that must not wait out the full poster settle). */
    suspend fun awaitNotScrolling() {
        while (scrolling.get()) {
            val seen = activityVersion.value
            activityVersion.first { it != seen }
        }
    }
}

/**
 * Density-aware poster decode size, smoothness-first (v1.2.210).
 * v1.2.200 raised GT 6-class grid decode to 420x630: ~2x the
 * pixels of the proven 300x450, a new Coil memory-cache key for
 * every poster, and slower first paint/scroll. Cap at the proven
 * instant sizes; density only scales DOWN on low-density devices.
 * Frame smoothness beats marginal sharpness (Mohammed).
 */
/**
 * Browse-order poster prewarm policy (v1.2.227 audit B).
 * The old prewarm warmed raw catalog order (up to 72
 * requests), which is not the order the grid shows after
 * sort/dedupe/hidden filtering, so the first screenful
 * still decoded cold. Selection now takes the prepared
 * browse result in display order, bounded to the first
 * screenfuls, distinct non-blank icons only. The caller
 * enqueues with the exact grid decode size, cache key and
 * hardware-bitmap flag the visible cards use, gated on
 * scroll/poster idle, skipping memory-cache hits.
 */
object PosterPrewarm {
    const val MAX_PER_SECTION = 24

    fun select(
        browseOrdered: List<StreamItem>,
        cap: Int = MAX_PER_SECTION,
    ): List<String> {
        if (cap <= 0) return emptyList()
        val seen = HashSet<String>()
        val out = ArrayList<String>(minOf(cap, browseOrdered.size))
        for (item in browseOrdered) {
            // Same w342 grid URL visible cards request, so
            // the prewarmed memory-cache entry actually hits.
            val icon = TmdbImageUrl.gridUrl(item.icon)
            if (icon.isBlank() || !seen.add(icon)) continue
            out += icon
            if (out.size >= cap) break
        }
        return out
    }

    /** Exact memory-cache key visible grid cards use. */
    fun cacheKey(url: String, decode: Pair<Int, Int>): String =
        "$url|${decode.first}x${decode.second}"
}

/**
 * Browse window-expansion budget (v1.2.227 audit B, P2
 * animation scheduling): expanding the lazy window mid-fling
 * re-runs key mapping over the whole window and composes a
 * burst of entering cards (each with Animation v2 entrance
 * + press/dwell/rating effects). Expansions are coalesced
 * to at most one per [MIN_INTERVAL_MS] while the window is
 * comfortably ahead; when the viewport is within
 * [URGENT_MARGIN] of the window end expansion is immediate,
 * so the grid can never hit a blank end. No visual change:
 * same chunk, same cards, same Animation v2.
 */
object BrowseWindow {
    const val CHUNK = 150
    const val NEAR_END_MARGIN = 60
    const val URGENT_MARGIN = 15
    const val MIN_INTERVAL_MS = 120L

    fun shouldExpand(
        nowMs: Long,
        lastExpansionMs: Long,
        lastVisibleIndex: Int,
        visibleCount: Int,
        total: Int,
    ): Boolean {
        if (visibleCount >= total) return false
        if (lastVisibleIndex < visibleCount - NEAR_END_MARGIN) {
            return false
        }
        if (lastVisibleIndex >= visibleCount - URGENT_MARGIN) {
            return true
        }
        return nowMs - lastExpansionMs >= MIN_INTERVAL_MS
    }

    fun expandedCount(visibleCount: Int, total: Int): Int =
        (visibleCount + CHUNK).coerceAtMost(total)
}

// PosterDecodeSize moved to :core (integration K,
// same package) so :ui needs no :data edge for it.

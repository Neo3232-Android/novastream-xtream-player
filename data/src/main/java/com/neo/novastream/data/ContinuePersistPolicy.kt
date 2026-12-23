package com.neo.novastream.data

/**
 * Pure timing policy for coalescing Continue Watching + History
 * persistence (structural polish phase 1).
 *
 * Playback position ticks arrive every five seconds. Persisting
 * every tick rewrote the whole preferences file twice; the
 * in-memory state remains exact and synchronous, while disk
 * writes are throttled to one steady-state write per
 * [STEADY_INTERVAL_MS]. Explicit flushes (player exit, app
 * background, remove/restore/clear, finished transition) always
 * write immediately, so normal resume remains exact. Only a
 * hard process kill with no exit/background callback can lose
 * the last interval.
 */
object ContinuePersistPolicy {
    const val STEADY_INTERVAL_MS = 15_000L
    const val BURST_DEBOUNCE_MS = 1_000L

    sealed interface Decision {
        data object Write : Decision
        data class Wait(val delayMs: Long) : Decision
    }

    fun decide(
        nowMs: Long,
        lastWriteMs: Long,
        dirtySinceMs: Long,
        immediate: Boolean,
    ): Decision {
        if (immediate || dirtySinceMs <= 0L) return Decision.Write
        val debounceWait = dirtySinceMs + BURST_DEBOUNCE_MS - nowMs
        val throttleWait = if (lastWriteMs > 0L) {
            lastWriteMs + STEADY_INTERVAL_MS - nowMs
        } else {
            0L
        }
        val wait = maxOf(debounceWait, throttleWait)
        return if (wait <= 0L) Decision.Write else Decision.Wait(wait)
    }

    /**
     * True when a playback tick carries no new information: the
     * same Continue entry is already at the front with the same
     * position/duration and History already mirrors it. Paused
     * tickers and repeated cast polls then do no state or disk
     * work at all.
     */
    /** Below this, a position never replaces a saved resume. */
    const val RESUME_FLOOR_MS = 5_000L

    /**
     * Resume-zero guard (audit slice 5): a ticker/stop/error
     * save at (or near) zero must never delete an existing
     * Continue/history/download resume. Players report 0 when
     * they error, reset, or are released before the exit save
     * reads them; that is "unknown", not "user restarted".
     * Only a finished title (>95%, handled by the caller) or a
     * real position at/after [RESUME_FLOOR_MS] may replace the
     * saved spot. [existingPositionsMs] are the saved spots
     * (Continue, history, download resume); any real one
     * preserves.
     */
    fun shouldPreserveResume(
        positionMs: Long,
        finished: Boolean,
        existingPositionsMs: Collection<Long>,
    ): Boolean {
        if (finished) return false
        if (positionMs >= RESUME_FLOOR_MS) return false
        return existingPositionsMs.any { it >= RESUME_FLOOR_MS }
    }

    fun isUnchangedTick(
        continueFrontKey: String?,
        continueFrontPositionMs: Long,
        continueFrontDurationMs: Long,
        historyMatches: Boolean,
        historyPositionMs: Long,
        historyDurationMs: Long,
        historyFinished: Boolean?,
        key: String,
        positionMs: Long,
        durationMs: Long,
        finished: Boolean,
    ): Boolean {
        if (finished) return false
        if (positionMs < 5_000L) return false
        return continueFrontKey == key &&
            continueFrontPositionMs == positionMs &&
            continueFrontDurationMs == durationMs &&
            historyMatches &&
            historyPositionMs == positionMs &&
            historyDurationMs == durationMs &&
            historyFinished == false
    }
}

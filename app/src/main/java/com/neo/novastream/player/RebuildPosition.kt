package com.neo.novastream.player

/**
 * Where a rebuilt player (buffer profile / user-agent / headers /
 * audio-delay processor change, audio-chain error fallback) starts.
 *
 * Audit v1.2.83: the old code used `rebuildResumeMs` when set and
 * the ORIGINAL request resume position otherwise, and never cleared
 * `rebuildResumeMs` after consuming it. So a buffer/UA rebuild
 * mid-movie jumped back to the title's starting resume point, and a
 * second rebuild reused the first rebuild's stale position. An
 * explicit capture (delay toggle) wins exactly once; otherwise the
 * last ticker position is the current spot; the request resume
 * point is only for a player that has not started yet.
 */
object RebuildPosition {

    /**
     * @param explicitResumeMs position captured by the rebuild
     *   trigger, or -1 when the rebuild has no explicit capture.
     *   0 is a real capture (user restarted the title) and wins.
     * @param lastKnownPositionMs latest ticker position (0 = the
     *   player never reported progress).
     * @param requestResumeMs resume point the title was opened with.
     * @param isLive live streams rejoin at the live edge unless an
     *   explicit capture says otherwise (delay toggle / error).
     */
    fun startMs(
        explicitResumeMs: Long,
        lastKnownPositionMs: Long,
        requestResumeMs: Long,
        isLive: Boolean,
    ): Long = when {
        explicitResumeMs >= 0L -> explicitResumeMs
        isLive -> 0L
        lastKnownPositionMs > 0L -> lastKnownPositionMs
        else -> requestResumeMs.coerceAtLeast(0L)
    }
}

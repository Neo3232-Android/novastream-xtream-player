package com.neo.novastream.ui

/**
 * Updater flow decisions, split out of AppViewModel
 * (v229 slice 9, first god-file domain split). Pure
 * functions only: the ViewModel still owns state, store
 * reads and the download/install jobs, so behavior,
 * design and animation are unchanged. Unit-tested in
 * V229Slice89Test.
 */
internal object UpdaterFlow {

    /** Automatic check every launch/foreground; only a
     *  60s in-memory de-dupe stops launch+resume double-fire.
     *  Manifest is tiny/ETag-cached, API is fallback only.
     *  The old 6h persisted throttle made Mohammed miss
     *  releases until manual check. */
    const val AUTO_DEDUPE_MS: Long = 60_000L

    /** A "Later" tap suppresses the auto-pop this long
     *  (the update badge remains either way). */
    const val LATER_SUPPRESS_MS: Long = 24 * 60 * 60 * 1000L

    /**
     * True when an automatic check may run now. Manual
     * checks always run; automatic ones are de-duped
     * against the last automatic check start.
     */
    fun autoCheckDue(
        manual: Boolean,
        nowMs: Long,
        lastAutoCheckMs: Long,
    ): Boolean =
        manual || nowMs - lastAutoCheckMs >= AUTO_DEDUPE_MS

    /**
     * True when a recent explicit "Later" for exactly this
     * version suppresses the automatic dialog pop. Manual
     * checks are never suppressed. [dismissed] is the stored
     * "version|epochMs" record ("" when never dismissed).
     */
    fun laterSuppressesPop(
        manual: Boolean,
        dismissed: String,
        latestVersion: String,
        nowMs: Long,
    ): Boolean {
        if (manual) return false
        val dismissedVersion = dismissed.substringBefore('|')
        val dismissedAt = dismissed.substringAfter('|', "")
            .toLongOrNull() ?: 0L
        return dismissedVersion == latestVersion &&
            nowMs - dismissedAt < LATER_SUPPRESS_MS
    }

    /** Stored "Later" record for [version] at [nowMs]. */
    fun dismissedRecord(version: String, nowMs: Long): String =
        version + "|" + nowMs

    /**
     * Phase 6: may a check that found no newer release clear
     * a previously known update? Only a successful check that
     * actually saw releases proves "latest" (or the update
     * was withdrawn). A transient failure — offline, DNS,
     * rate limit, parse error, or an empty answer — proves
     * nothing, so the known update/badge must survive it
     * instead of vanishing until the next good check.
     */
    fun clearsKnownUpdate(
        checkFailed: Boolean,
        releasesSeen: Int,
    ): Boolean = !checkFailed && releasesSeen > 0

    /** Status line shown while an update is available. */
    fun availableStatus(version: String): String =
        "Update available: v" + version
}

package com.neo.novastream.ui

import com.neo.novastream.data.DownloadEntry

/**
 * Downloads feature ViewModel logic (audit ViewModel-extraction
 * batch): download-queue persistence decisions, extracted from
 * AppViewModel as pure functions so process-death behaviour is
 * unit-tested. AppViewModel owns the side effects (service,
 * store, state flows); this owns the queue rules.
 *
 * Queue persistence: [DownloadEntry.paused] is persisted with the
 * entry. After process death, paused entries restore as paused
 * (Resume continues the .part), and incomplete entries that were
 * queued/running when the process died are marked paused instead
 * of showing as failed/stuck — Resume re-resolves the title from
 * the catalog and continues the same .part file.
 */
object DownloadsViewModel {

    /** Ids to restore into the paused set on startup. */
    fun restoredPausedIds(entries: List<DownloadEntry>): Set<Long> =
        entries.filter { it.paused && it.downloadId < 0 }
            .map { it.downloadId }.toSet()

    fun markPaused(
        entries: List<DownloadEntry>,
        id: Long,
        paused: Boolean,
    ): List<DownloadEntry> = entries.map {
        if (it.downloadId == id && it.paused != paused) {
            it.copy(paused = paused)
        } else {
            it
        }
    }

    /**
     * Entries left incomplete by process death: in-app downloads
     * with no live job/progress and no completion. They become
     * paused (resumable), never silently failed. Completed
     * entries (storageUri/size known, or caller says complete)
     * and DownloadManager entries (system-owned) are untouched.
     */
    fun markInterruptedAsPaused(
        entries: List<DownloadEntry>,
        activeIds: Set<Long>,
        completedIds: Set<Long>,
    ): List<DownloadEntry> = entries.map { entry ->
        val interrupted = entry.downloadId < 0 &&
            !entry.paused &&
            entry.downloadId !in activeIds &&
            entry.downloadId !in completedIds &&
            entry.storageUri.isBlank() &&
            entry.sizeBytes <= 0L
        if (interrupted) entry.copy(paused = true) else entry
    }

    /**
     * Entries interrupted by process death that were NOT paused
     * by the user: these auto-resume once the catalog can
     * re-resolve them (audit integration H). User-paused entries
     * are never auto-resumed — pause is an explicit choice.
     * Same interruption predicate as [markInterruptedAsPaused],
     * which still marks them paused in storage until the
     * auto-resume actually starts, so a second death before
     * the catalog loads loses nothing.
     */
    fun autoResumeEntries(
        entries: List<DownloadEntry>,
        activeIds: Set<Long>,
        completedIds: Set<Long>,
    ): List<DownloadEntry> = entries.filter { entry ->
        entry.downloadId < 0 &&
            !entry.paused &&
            entry.downloadId !in activeIds &&
            entry.downloadId !in completedIds &&
            entry.storageUri.isBlank() &&
            entry.sizeBytes <= 0L
    }

    /**
     * True when [entry] has no usable bundled subtitle in
     * [language] (the download-subtitle setting; blank = the
     * feature is off, so nothing is ever "missing").
     */
    fun needsSubtitle(entry: DownloadEntry, language: String): Boolean {
        if (language.isBlank()) return false
        return entry.subtitles.none {
            it.language.equals(language, ignoreCase = true) &&
                it.fileName.isNotBlank()
        }
    }

    /**
     * Newest entries still missing their bundled subtitle,
     * bounded so a startup retry pass can never burst the
     * subtitle provider (audit integration H).
     */
    fun subtitleRetryEntries(
        entries: List<DownloadEntry>,
        language: String,
        cap: Int = 10,
    ): List<DownloadEntry> = entries
        .filter { needsSubtitle(it, language) }
        .sortedByDescending { it.createdAt }
        .take(cap.coerceAtLeast(0))
}

package com.neo.novastream.data

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Live recording scheduler/storage logic (audit P2, subset G).
 * Pure planning only: rules, occurrence expansion, conflict and
 * storage decisions, retention pruning and the job state
 * machine. The parent owns the actual capture (stream copy to a
 * .ts file, foreground service / WorkManager trigger, exact
 * alarm) and persists rules/jobs (both are @Serializable for
 * Store, like EpgReminder). Recordings are device-local: they
 * never enter Bridge sync, same rule as downloads.
 *
 * Times are epoch seconds (EPG convention in this codebase);
 * weekly recurrence is wall-clock in the device zone so a
 * 20:00 show stays 20:00 across DST.
 */
@Serializable
data class RecordingRule(
    val id: String,
    val profileId: String,
    val channelId: String,
    val channelName: String,
    val title: String,
    /** First (or only) occurrence, programme start/end. */
    val startEpochSec: Long,
    val endEpochSec: Long,
    /** Padding added around every occurrence when capturing. */
    val prePadSec: Long = DEFAULT_PRE_PAD_SEC,
    val postPadSec: Long = DEFAULT_POST_PAD_SEC,
    /** Bit mask of java.time.DayOfWeek values (Mon=bit0..Sun=bit6)
     *  for a weekly series rule; 0 = one-off. The wall-clock time
     *  and duration come from start/end. */
    val weeklyDaysMask: Int = 0,
    val enabled: Boolean = true,
    val createdAtMs: Long = 0L,
) {
    val isWeekly: Boolean get() = weeklyDaysMask != 0
    val durationSec: Long get() = (endEpochSec - startEpochSec).coerceAtLeast(0)

    companion object {
        const val DEFAULT_PRE_PAD_SEC = 60L
        const val DEFAULT_POST_PAD_SEC = 300L

        fun dayBit(day: DayOfWeek): Int = 1 shl (day.value - 1)

        /** Rule straight from a guide programme. */
        fun fromProgram(
            id: String,
            profileId: String,
            channel: StreamItem,
            program: EpgProgram,
            weeklyDaysMask: Int = 0,
            createdAtMs: Long = 0L,
        ): RecordingRule = RecordingRule(
            id = id,
            profileId = profileId,
            channelId = channel.id,
            channelName = channel.name,
            title = program.title,
            startEpochSec = program.start,
            endEpochSec = program.end,
            weeklyDaysMask = weeklyDaysMask,
            createdAtMs = createdAtMs,
        )
    }
}

/** One concrete capture window (padding already applied). */
@Serializable
data class RecordingOccurrence(
    val ruleId: String,
    val channelId: String,
    val title: String,
    /** Programme window. */
    val programStartEpochSec: Long,
    val programEndEpochSec: Long,
    /** Capture window: programme plus rule padding. */
    val captureStartEpochSec: Long,
    val captureEndEpochSec: Long,
) {
    val captureDurationSec: Long
        get() = (captureEndEpochSec - captureStartEpochSec).coerceAtLeast(0)

    fun overlaps(other: RecordingOccurrence): Boolean =
        captureStartEpochSec < other.captureEndEpochSec &&
            other.captureStartEpochSec < captureEndEpochSec
}

@Serializable
enum class RecordingJobState {
    SCHEDULED, RECORDING, COMPLETED, FAILED, CANCELLED;

    val isTerminal: Boolean
        get() = this == COMPLETED || this == FAILED || this == CANCELLED

    /** Legal next states; terminal states never move again. */
    fun canTransitionTo(next: RecordingJobState): Boolean = when (this) {
        SCHEDULED -> next == RECORDING || next == CANCELLED || next == FAILED
        RECORDING -> next == COMPLETED || next == FAILED || next == CANCELLED
        COMPLETED, FAILED, CANCELLED -> false
    }
}

@Serializable
data class RecordingJob(
    val id: String,
    val occurrence: RecordingOccurrence,
    val state: RecordingJobState = RecordingJobState.SCHEDULED,
    /** File in the recordings folder ("" until capture starts). */
    val fileName: String = "",
    val sizeBytes: Long = 0L,
    val failureReason: String = "",
    val updatedAtMs: Long = 0L,
) {
    /** Move state if legal; illegal moves return this unchanged
     *  so a late callback can never resurrect a finished job. */
    fun transition(
        next: RecordingJobState,
        nowMs: Long,
        failureReason: String = this.failureReason,
    ): RecordingJob =
        if (state.canTransitionTo(next)) {
            copy(state = next, failureReason = failureReason, updatedAtMs = nowMs)
        } else {
            this
        }

    /**
     * Kill-resume (audit slice 5): a job left RECORDING by a
     * killed process whose capture window is still open goes
     * back to SCHEDULED so the scheduler restarts capture into
     * the same file (append). Only from RECORDING; terminal
     * jobs never resurrect.
     */
    fun requeueAfterKill(nowMs: Long): RecordingJob =
        if (state == RecordingJobState.RECORDING) {
            copy(
                state = RecordingJobState.SCHEDULED,
                failureReason = "",
                updatedAtMs = nowMs,
            )
        } else {
            this
        }
}

object RecordingPlanner {

    /** Assumed capture bitrate when the provider gives none:
     *  ~6 Mbit/s covers typical HD live; storage checks use it
     *  only to warn/refuse early, never to truncate a capture. */
    const val DEFAULT_BYTES_PER_SEC = 750_000L

    /**
     * Next [count] occurrences of [rule] whose capture window
     * ends after [fromEpochSec] (an in-progress occurrence is
     * included so a late scheduler start can still join it).
     * Disabled or invalid rules yield nothing.
     */
    fun nextOccurrences(
        rule: RecordingRule,
        fromEpochSec: Long,
        count: Int = 8,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<RecordingOccurrence> {
        if (!rule.enabled || count <= 0 || rule.durationSec <= 0) {
            return emptyList()
        }
        if (!rule.isWeekly) {
            val occurrence = occurrence(rule, rule.startEpochSec)
            return if (occurrence.captureEndEpochSec > fromEpochSec) {
                listOf(occurrence)
            } else {
                emptyList()
            }
        }
        val firstLocal = LocalDateTime.ofInstant(
            Instant.ofEpochSecond(rule.startEpochSec), zone,
        )
        val out = ArrayList<RecordingOccurrence>(count)
        // Scan day by day from the earlier of rule start / from,
        // bounded so a bad mask can never loop forever.
        var date = minOf(
            firstLocal.toLocalDate(),
            LocalDateTime.ofInstant(
                Instant.ofEpochSecond(fromEpochSec), zone,
            ).toLocalDate(),
        ).minusDays(1)
        var scanned = 0
        while (out.size < count && scanned < MAX_SCAN_DAYS) {
            if (rule.weeklyDaysMask and RecordingRule.dayBit(date.dayOfWeek) != 0) {
                val localStart = LocalDateTime.of(date, firstLocal.toLocalTime())
                val start = localStart.atZone(zone).toEpochSecond()
                if (start >= rule.startEpochSec) {
                    val occurrence = occurrence(rule, start)
                    if (occurrence.captureEndEpochSec > fromEpochSec) {
                        out += occurrence
                    }
                }
            }
            date = date.plusDays(1)
            scanned++
        }
        return out
    }

    private const val MAX_SCAN_DAYS = 370

    private fun occurrence(
        rule: RecordingRule,
        programStartEpochSec: Long,
    ): RecordingOccurrence = RecordingOccurrence(
        ruleId = rule.id,
        channelId = rule.channelId,
        title = rule.title,
        programStartEpochSec = programStartEpochSec,
        programEndEpochSec = programStartEpochSec + rule.durationSec,
        captureStartEpochSec = programStartEpochSec -
            rule.prePadSec.coerceAtLeast(0),
        captureEndEpochSec = programStartEpochSec + rule.durationSec +
            rule.postPadSec.coerceAtLeast(0),
    )

    enum class ConflictReason { TOO_MANY_CONCURRENT, NOT_ENOUGH_STORAGE, IN_PAST }

    data class Plan(
        /** Occurrences cleared to capture, start order. */
        val accepted: List<RecordingOccurrence>,
        /** Occurrences refused, with why — surfaced to the user,
         *  never silently dropped. */
        val rejected: List<Pair<RecordingOccurrence, ConflictReason>>,
        /** Total estimated bytes for [accepted]. */
        val estimatedBytes: Long,
    )

    /**
     * Decide a batch of upcoming occurrences against the
     * provider connection budget ([maxConcurrent] — recording
     * uses a connection just like watching) and free space.
     * Earlier starts win; ties break by rule id so the plan is
     * deterministic. [usableBytes] < 0 = unknown, never blocks
     * (same contract as DownloadStorage.hasEnoughSpace).
     */
    fun plan(
        occurrences: List<RecordingOccurrence>,
        nowEpochSec: Long,
        maxConcurrent: Int = 1,
        usableBytes: Long = -1L,
        bytesPerSec: Long = DEFAULT_BYTES_PER_SEC,
    ): Plan {
        val accepted = ArrayList<RecordingOccurrence>()
        val rejected = ArrayList<Pair<RecordingOccurrence, ConflictReason>>()
        var estimated = 0L
        val ordered = occurrences.sortedWith(
            compareBy({ it.captureStartEpochSec }, { it.ruleId }),
        )
        for (occurrence in ordered) {
            when {
                occurrence.captureEndEpochSec <= nowEpochSec ->
                    rejected += occurrence to ConflictReason.IN_PAST
                accepted.count { it.overlaps(occurrence) } >=
                    maxConcurrent.coerceAtLeast(1) ->
                    rejected += occurrence to
                        ConflictReason.TOO_MANY_CONCURRENT
                !DownloadStorage.hasEnoughSpace(
                    usableBytes,
                    estimated + estimateBytes(occurrence, bytesPerSec),
                ) ->
                    rejected += occurrence to
                        ConflictReason.NOT_ENOUGH_STORAGE
                else -> {
                    accepted += occurrence
                    estimated += estimateBytes(occurrence, bytesPerSec)
                }
            }
        }
        return Plan(accepted, rejected, estimated)
    }

    fun estimateBytes(
        occurrence: RecordingOccurrence,
        bytesPerSec: Long = DEFAULT_BYTES_PER_SEC,
    ): Long = occurrence.captureDurationSec *
        bytesPerSec.coerceAtLeast(0)

    /**
     * Deterministic, filesystem-safe, UNIQUE capture file name
     * (audit slice 5): title + start alone collided for two
     * channels/profiles recording same-titled programmes at the
     * same time, and append-mode capture then merged them into
     * one corrupt file. The suffix hashes rule+channel+start,
     * so distinct occurrences never share a file while the
     * same occurrence (kill-resume) always finds its own.
     */
    fun fileNameFor(occurrence: RecordingOccurrence): String {
        val safeTitle = occurrence.title
            .replace(Regex("[^\\p{L}\\p{N}]+"), "-")
            .trim('-')
            .take(60)
            .ifBlank { "recording" }
        val unique = "%08x".format(
            (occurrence.ruleId + "|" + occurrence.channelId +
                "|" + occurrence.programStartEpochSec)
                .hashCode(),
        )
        return "$safeTitle-${occurrence.programStartEpochSec}" +
            "-$unique.ts"
    }

    /** Free-space reserve a capture must never eat into. */
    const val DISK_RESERVE_BYTES = 100L * 1024 * 1024

    /**
     * Hard byte cap for one capture file (audit slice 5): the
     * schedule-time estimate can be far below a high-bitrate
     * channel's real rate, so capture stops cleanly before it
     * fills the disk. Cap = bytes already in the file plus
     * usable space minus [DISK_RESERVE_BYTES]. Unknown usable
     * space (< 0) = no cap (Long.MAX_VALUE), same contract as
     * the planner. Never below the existing file size.
     */
    fun captureByteCap(
        usableBytes: Long,
        existingFileBytes: Long,
    ): Long {
        val existing = existingFileBytes.coerceAtLeast(0L)
        if (usableBytes < 0L) return Long.MAX_VALUE
        val room = (usableBytes - DISK_RESERVE_BYTES)
            .coerceAtLeast(0L)
        return existing + room
    }

    /** True when the capture file has reached its disk cap. */
    fun diskCapReached(fileBytes: Long, capBytes: Long): Boolean =
        capBytes != Long.MAX_VALUE && fileBytes >= capBytes

    /**
     * Retention: which finished jobs to delete so completed
     * recordings fit [maxTotalBytes] (<= 0 = unlimited) and none
     * is older than [keepDays] (<= 0 = keep forever). Oldest
     * first; scheduled/recording jobs are never pruned.
     */
    fun retentionPrune(
        jobs: List<RecordingJob>,
        nowMs: Long,
        maxTotalBytes: Long = 0L,
        keepDays: Int = 0,
    ): List<RecordingJob> {
        val finished = jobs
            .filter { it.state == RecordingJobState.COMPLETED }
            .sortedBy { it.occurrence.programStartEpochSec }
        val prune = LinkedHashSet<RecordingJob>()
        if (keepDays > 0) {
            val cutoffMs = nowMs - keepDays.toLong() * 86_400_000L
            finished.filter {
                it.occurrence.programEndEpochSec * 1000L < cutoffMs
            }.forEach { prune += it }
        }
        if (maxTotalBytes > 0) {
            var total = finished.sumOf { it.sizeBytes.coerceAtLeast(0) }
            for (job in finished) {
                if (total <= maxTotalBytes) break
                if (prune.add(job)) {
                    total -= job.sizeBytes.coerceAtLeast(0)
                }
            }
        }
        return finished.filter { it in prune }
    }
}

/**
 * P3: recording headers must not leak cross-host. HLS segments
 * commonly live on a CDN host different from the provider host
 * the headers (Cookie/Authorization/Referer) were meant for.
 * Same-host requests keep everything; cross-host keeps only
 * User-Agent. Pure + unit-tested.
 */
object RecordingHeaders {
    private val sensitive = setOf(
        "authorization", "cookie", "referer", "x-api-key",
        "x-auth-token", "proxy-authorization",
    )

    fun hostOf(url: String): String? = runCatching {
        java.net.URI(url).host?.lowercase()
    }.getOrNull()

    fun forRequest(
        url: String,
        originUrl: String,
        headers: Map<String, String>,
    ): Map<String, String> {
        val host = hostOf(url)
        val originHost = hostOf(originUrl)
        if (host != null && host == originHost) return headers
        return headers.filterKeys { name ->
            name.lowercase() !in sensitive
        }
    }
}

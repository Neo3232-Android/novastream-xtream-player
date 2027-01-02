package com.neo.novastream.data

import android.content.Context
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Exact-action stutter trace (Mohammed approved 2027-01-02).
 *
 * Summary diagnostics could not locate the felt stutter: the
 * FrameMetrics TOTAL sampler and JankStats measure different
 * things, and neither kept the worst second. This capture is
 * explicit-tap only, local only, fixed-field only (screen
 * budget, scroll/playback flags, frame phases, poster counts,
 * lane counters) — no credentials, titles, URLs or history
 * can enter it because no free text is ever recorded. It is
 * never sent automatically; Share/Copy are Mohammed's tap.
 * The newest finished trace is kept on the phone so it can
 * be shared after returning to Settings (or after a reopen).
 */
/**
 * Device-local timestamp for shareable reports
 * (Mohammed 2027-01-02): trace/diagnostics "Generated"
 * must read in the phone's own timezone with the zone
 * name + offset (Egypt: Africa/Cairo GMT+02:00; another
 * country: that device's zone), never bare UTC.
 */
object LocalTimestamp {
    private val formatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern(
            "yyyy-MM-dd HH:mm:ss.SSS", Locale.US,
        )

    fun format(
        epochMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val zoned = Instant.ofEpochMilli(epochMs).atZone(zone)
        val offset = zoned.offset
        val sign = if (offset.totalSeconds < 0) "-" else "+"
        val abs = kotlin.math.abs(offset.totalSeconds)
        val offsetText = "GMT%s%02d:%02d".format(
            Locale.US, sign, abs / 3600, (abs % 3600) / 60,
        )
        return "${formatter.format(zoned)} ${zone.id} " +
            "($offsetText)"
    }
}

object TraceCapture {

    data class State(
        val active: Boolean = false,
        val startedAtMs: Long = 0L,
        val endsAtMs: Long = 0L,
        val hasReport: Boolean = false,
        val reportFrames: Int = 0,
        val reportWorstMs: Long = 0L,
    )

    data class Frame(
        val atMs: Long,
        val totalMs: Long,
        val phasesMs: Map<String, Long>,
        val screen: String,
        val scrolling: Boolean,
        val playback: Boolean,
        val startup: Boolean,
        val posterPending: Int,
        val prefetchPending: Int,
        val lanes: String,
    )

    const val MIN_DURATION_MS = 10_000L
    const val MAX_DURATION_MS = 30_000L
    private const val MAX_FRAMES = 5_000
    private const val MAX_REPORT_CHARS = 48_000
    private const val LANE_SAMPLE_MS = 100L
    private val PHASES = listOf(
        "input", "anim", "layout", "draw", "sync",
        "issue", "swap", "gpu", "unknown",
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    @Volatile private var reportFile: File? = null
    @Volatile private var metadataLine: String = "unknown"
    private var startedAtMs = 0L
    private var endsAtMs = 0L
    private var plannedMs = 0L
    private val frames = ArrayList<Frame>()
    private var jankStatsFrames = 0L
    private var jankStatsJanky = 0L
    private var jankStatsScrolling = 0L
    private var startEngineLine = ""
    private var startLaneTotals: Map<String, LongArray> = emptyMap()
    private var lastLaneSampleAtMs = 0L
    private var lastLaneLine = ""
    private var lastReport: String? = null
    private var lastReportFrames = 0
    private var lastReportWorstMs = 0L

    fun init(context: Context, metadata: String) {
        reportFile = File(
            context.filesDir, "diagnostics-last-trace.txt",
        )
        metadataLine = Diagnostics.safeMetadata(metadata)
        synchronized(this) {
            lastReport = reportFile
                ?.takeIf { it.exists() }
                ?.let { runCatching { it.readText() }.getOrNull() }
                ?.takeIf { it.startsWith(HEADER) }
                ?.take(MAX_REPORT_CHARS)
            lastReportFrames = lastReport
                ?.let { Regex("frames=(\\d+)").find(it) }
                ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            lastReportWorstMs = lastReport
                ?.let { Regex("max=(\\d+)ms").find(it) }
                ?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
            publishLocked()
        }
    }

    @Synchronized
    fun isActive(): Boolean = startedAtMs > 0L

    /** Start one exact-action capture. Duration is clamped
     *  to the approved 10–30s window. Starting replaces any
     *  capture already running; the previous finished
     *  report stays shareable until this one finishes. */
    @Synchronized
    fun start(
        durationMs: Long = MAX_DURATION_MS,
        nowMs: Long = System.currentTimeMillis(),
    ): State {
        plannedMs = durationMs.coerceIn(
            MIN_DURATION_MS, MAX_DURATION_MS,
        )
        startedAtMs = nowMs
        endsAtMs = nowMs + plannedMs
        frames.clear()
        jankStatsFrames = 0L
        jankStatsJanky = 0L
        jankStatsScrolling = 0L
        startEngineLine = PerformanceEngine.diagnosticsLine()
        startLaneTotals = laneTotals()
        lastLaneSampleAtMs = 0L
        lastLaneLine = PerformanceEngine.traceLaneLine()
        publishLocked()
        return _state.value
    }

    /** One FrameMetrics frame from MainActivity's off-main
     *  listener. Cheap when inactive: one volatile-style
     *  check under the same lock the listener already
     *  serializes on. Lane counters are sampled at most
     *  every 100ms (and on janky frames) so the trace does
     *  not become the stutter it is measuring. */
    fun recordFrame(
        totalMs: Long,
        phasesMs: Map<String, Long>?,
        startup: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        synchronized(this) {
            if (startedAtMs == 0L || totalMs < 0L) return
            if (nowMs >= endsAtMs) {
                finishLocked(endsAtMs)
                return
            }
            val total = totalMs.coerceAtMost(10_000L)
            if (total > 16L ||
                nowMs - lastLaneSampleAtMs >= LANE_SAMPLE_MS
            ) {
                lastLaneLine = PerformanceEngine.traceLaneLine()
                lastLaneSampleAtMs = nowMs
            }
            if (frames.size < MAX_FRAMES) {
                frames.add(
                    Frame(
                        atMs = (nowMs - startedAtMs)
                            .coerceAtLeast(0L),
                        totalMs = total,
                        phasesMs = PHASES.associateWith {
                            (phasesMs?.get(it) ?: 0L)
                                .coerceIn(0L, 10_000L)
                        },
                        screen = PerformanceEngine.screenBudget
                            .name.lowercase(),
                        scrolling = BackgroundWorkGate
                            .isScrolling(),
                        playback = BackgroundWorkGate
                            .isPlaybackActive(),
                        startup = startup,
                        posterPending = PosterLoads
                            .effectivePending(nowMs),
                        prefetchPending = PosterLoads
                            .effectivePrefetchPending(nowMs),
                        lanes = lastLaneLine,
                    ),
                )
            }
        }
    }

    /** Deterministic frame seam for behaviour tests: same
     *  recording path, explicit context instead of live
     *  singletons. */
    @Synchronized
    fun recordFrameForTest(frame: Frame, nowMs: Long) {
        if (startedAtMs == 0L) return
        if (nowMs >= endsAtMs) {
            finishLocked(endsAtMs)
            return
        }
        if (frames.size < MAX_FRAMES) frames.add(frame)
    }

    /** JankStats expected-duration verdict counted beside
     *  FrameMetrics TOTAL, so the two honest-but-different
     *  measures are finally in the same window. */
    @Synchronized
    fun noteJankFrame(isJank: Boolean, scrolling: Boolean) {
        if (startedAtMs == 0L) return
        jankStatsFrames++
        if (isJank) {
            jankStatsJanky++
            if (scrolling) jankStatsScrolling++
        }
    }

    /** Stop now (overlay/Settings tap) or auto-stop at the
     *  planned end. Returns the finished report, or the
     *  previous report when nothing was running. */
    @Synchronized
    fun stop(
        nowMs: Long = System.currentTimeMillis(),
    ): String? {
        if (startedAtMs != 0L) finishLocked(nowMs)
        return lastReport
    }

    /** Auto-stop check for the overlay ticker: finishes the
     *  capture even if no frame arrives at the deadline. */
    @Synchronized
    fun tick(nowMs: Long = System.currentTimeMillis()): State {
        if (startedAtMs != 0L && nowMs >= endsAtMs) {
            finishLocked(endsAtMs)
        }
        return _state.value
    }

    @Synchronized
    fun lastReport(): String? = lastReport

    @Synchronized
    fun clear() {
        startedAtMs = 0L
        endsAtMs = 0L
        frames.clear()
        lastReport = null
        lastReportFrames = 0
        lastReportWorstMs = 0L
        reportFile?.let { runCatching { it.delete() } }
        publishLocked()
    }

    fun clearForTest() {
        synchronized(this) {
            clear()
            metadataLine = "unknown"
        }
    }

    private fun laneTotals(): Map<String, LongArray> =
        PerformanceEngine.diagnostics().mapKeys {
            it.key.name.lowercase()
        }.mapValues { (_, d) ->
            longArrayOf(
                d.admitted, d.deferred, d.cancelled,
                d.succeeded, d.failed,
            )
        }

    private fun finishLocked(nowMs: Long) {
        val elapsed = (nowMs - startedAtMs).coerceAtLeast(0L)
        val report = formatReport(
            elapsedMs = elapsed,
            plannedMs = plannedMs,
            frames = frames.toList(),
            jankStatsFrames = jankStatsFrames,
            jankStatsJanky = jankStatsJanky,
            jankStatsScrolling = jankStatsScrolling,
            startEngineLine = startEngineLine,
            endEngineLine = PerformanceEngine.diagnosticsLine(),
            laneDeltas = laneDeltaLines(),
            metadata = metadataLine,
            generatedAtMs = System.currentTimeMillis(),
        )
        lastReport = report
        lastReportFrames = frames.size
        lastReportWorstMs = frames.maxOfOrNull { it.totalMs } ?: 0L
        reportFile?.let { file ->
            runCatching { file.writeText(report) }
        }
        startedAtMs = 0L
        endsAtMs = 0L
        frames.clear()
        publishLocked()
    }

    private fun laneDeltaLines(): List<String> {
        val end = laneTotals()
        return end.entries.sortedBy { it.key }.map { (lane, e) ->
            val s = startLaneTotals[lane] ?: LongArray(5)
            "$lane admitted+${e[0] - s[0]} " +
                "deferred+${e[1] - s[1]} " +
                "cancelled+${e[2] - s[2]} " +
                "ok+${e[3] - s[3]} fail+${e[4] - s[4]}"
        }
    }

    private fun publishLocked() {
        _state.value = State(
            active = startedAtMs > 0L,
            startedAtMs = startedAtMs,
            endsAtMs = endsAtMs,
            hasReport = lastReport != null,
            reportFrames = lastReportFrames,
            reportWorstMs = lastReportWorstMs,
        )
    }

    const val HEADER = "Streamora trace capture (local, redacted)"

    /** Pure report formatter (behaviour-tested). Fixed
     *  fields only: the worst frames and per-second
     *  timeline name the exact second, screen, scroll
     *  state, pipeline phases, poster load and background
     *  lanes — never content. */
    fun formatReport(
        elapsedMs: Long,
        plannedMs: Long,
        frames: List<Frame>,
        jankStatsFrames: Long,
        jankStatsJanky: Long,
        jankStatsScrolling: Long,
        startEngineLine: String,
        endEngineLine: String,
        laneDeltas: List<String>,
        metadata: String,
        generatedAtMs: Long,
    ): String = buildString {
        appendLine(HEADER)
        appendLine("Generated: ${LocalTimestamp.format(generatedAtMs)}")
        appendLine("Device/app: ${Diagnostics.safeMetadata(metadata)}")
        appendLine(
            "Planned: ${plannedMs / 1000}s " +
                "captured: ${elapsedMs}ms frames=${frames.size}",
        )
        val totals = frames.map { it.totalMs }.sorted()
        fun pct(p: Int): Long = if (totals.isEmpty()) 0L else {
            totals[((totals.size * p + 99) / 100 - 1)
                .coerceIn(0, totals.lastIndex)]
        }
        appendLine(
            "FrameMetrics TOTAL: p50=${pct(50)}ms " +
                "p95=${pct(95)}ms p99=${pct(99)}ms " +
                "max=${totals.lastOrNull() ?: 0L}ms",
        )
        appendLine(
            "Over budget: >8ms(120Hz)=${frames.count { it.totalMs > 8L }} " +
                ">16ms=${frames.count { it.totalMs > 16L }} " +
                ">33ms=${frames.count { it.totalMs > 33L }} " +
                ">50ms=${frames.count { it.totalMs > 50L }}",
        )
        appendLine(
            "JankStats expected-duration: frames=$jankStatsFrames " +
                "janky=$jankStatsJanky scrollingJanky=$jankStatsScrolling",
        )
        val scrolling = frames.filter { it.scrolling }
        appendLine(
            "Scrolling frames=${scrolling.size} " +
                "scrolling>16ms=${scrolling.count { it.totalMs > 16L }} " +
                "playbackFrames=${frames.count { it.playback }} " +
                "startupFrames=${frames.count { it.startup }}",
        )
        frames.groupBy { it.screen }.entries
            .sortedBy { it.key }.forEach { (screen, list) ->
                appendLine(
                    "Screen $screen: frames=${list.size} " +
                        ">16ms=${list.count { it.totalMs > 16L }} " +
                        "max=${list.maxOf { it.totalMs }}ms",
                )
            }
        appendLine(
            "Phases total/avg/max ms: " + PHASES.joinToString(" ") {
                val values = frames.map { f -> f.phasesMs[it] ?: 0L }
                val sum = values.sum()
                val avg = if (values.isEmpty()) 0L
                else sum / values.size
                "$it=$sum/$avg/${values.maxOrNull() ?: 0L}"
            },
        )
        val dominant = frames.filter { it.totalMs > 16L }
            .mapNotNull { f ->
                f.phasesMs.maxByOrNull { it.value }?.key
            }.groupingBy { it }.eachCount().entries
            .sortedByDescending { it.value }
            .joinToString(" ") { "${it.key}=${it.value}" }
            .ifBlank { "none" }
        appendLine("Dominant phase of >16ms frames: $dominant")
        appendLine(
            "Poster load: maxPending=" +
                "${frames.maxOfOrNull { it.posterPending } ?: 0} " +
                "maxPrefetch=" +
                "${frames.maxOfOrNull { it.prefetchPending } ?: 0}",
        )
        appendLine()
        appendLine("Timeline (per second):")
        if (frames.isEmpty()) {
            appendLine("  no frames captured")
        } else {
            frames.groupBy { it.atMs / 1000L }.entries
                .sortedBy { it.key }.forEach { (second, list) ->
                    val worst = list.maxByOrNull { it.totalMs }
                    appendLine(
                        "  t=${second}s frames=${list.size} " +
                            ">16ms=${list.count { it.totalMs > 16L }} " +
                            "max=${worst?.totalMs ?: 0L}ms " +
                            "scrollFrames=${list.count { it.scrolling }} " +
                            "screens=" + list.map { it.screen }
                            .distinct().joinToString(",") + " " +
                            "posterMax=" +
                            "${list.maxOf { it.posterPending }}/" +
                            "${list.maxOf { it.prefetchPending }}",
                    )
                }
        }
        appendLine()
        appendLine("Worst frames:")
        frames.sortedByDescending { it.totalMs }.take(20)
            .forEach { f ->
                appendLine(
                    "  t=${f.atMs}ms total=${f.totalMs}ms " +
                        "screen=${f.screen} scrolling=${f.scrolling} " +
                        "playback=${f.playback} startup=${f.startup} " +
                        "poster=${f.posterPending}/${f.prefetchPending} " +
                        "phases[" + PHASES.joinToString(" ") {
                        "$it=${f.phasesMs[it] ?: 0L}"
                    } + "] lanes[${f.lanes}]",
                )
            }
        appendLine()
        appendLine("Background lanes during trace:")
        laneDeltas.forEach { appendLine("  $it") }
        appendLine("Engine at start: $startEngineLine")
        appendLine("Engine at stop: $endEngineLine")
        appendLine()
        appendLine(
            "Not included: passwords, username, server address, " +
                "stream URLs, watched titles, history, pairing codes.",
        )
        append("Saved on this phone only. Nothing was sent automatically.")
    }.take(MAX_REPORT_CHARS)
}

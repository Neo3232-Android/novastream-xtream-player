package com.neo.novastream.data

import android.content.Context
import android.os.Build
import java.io.File
import java.time.Instant
import java.util.ArrayDeque

/** Local-only diagnostics. Frame/event collection is opt-in;
 * crash recording is always on (Mohammed approved 2026-12-28)
 * because a crash that stops the app opening cannot be
 * explained if recording was off. Only the newest crash is
 * kept, on the phone only, redacted before saving, and it is
 * never sent automatically. */
object Diagnostics {
    data class Entry(val atMs: Long, val level: String, val tag: String, val message: String)

    /** Bounded local frame sample for the approved report.
     *  [janky] counts frames over the 60 fps budget (16 ms);
     *  [recentMs] is only the newest bars shown in preview. */
    data class FrameStats(
        val total: Int,
        val janky: Int,
        val p95Ms: Long,
        val recentMs: List<Long>,
    )

    private const val MAX = 300
    private const val MAX_FRAMES = 1_200
    private const val RETENTION_MS = 7L * 24 * 60 * 60 * 1000
    private const val MAX_CRASH_CHARS = 16_000
    private const val MAX_CAUSES = 5
    private const val MAX_FRAMES_PER_CAUSE = 80
    const val CRASH_HEADER = "Streamora crash report"
    private val entries = ArrayDeque<Entry>()
    private val frameDurationsMs = ArrayDeque<Long>()

    /** Frame phase attribution (v1.2.386): FrameMetrics
     *  TOTAL_DURATION said 539/1200 frames over 16ms while
     *  JankStats said 6/1496 janky — the total alone cannot
     *  say whether startup, draw, GPU, swap or idle-wait
     *  dominates, so jank fixes were guessing. Each sample
     *  now also keeps startup-vs-steady and, for janky
     *  frames, which pipeline phase was largest. */
    data class FrameSample(
        val totalMs: Long,
        val startup: Boolean,
        val dominantPhase: String,
    )
    private val frameSamples = ArrayDeque<FrameSample>()
    @Volatile private var crashFile: File? = null
    @Volatile private var appVersion: String = "unknown"
    @Volatile private var deviceModel: String = "unknown"
    @Volatile private var androidVersion: String = "unknown"
    @Volatile var enabled: Boolean = false
        private set
    @Volatile private var handlerInstalled = false

    fun init(context: Context, optIn: Boolean = false) {
        crashFile = File(context.filesDir, "diagnostics-last-crash.txt")
        appVersion = runCatching {
            val info = context.packageManager
                .getPackageInfo(context.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= 28) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION") info.versionCode.toLong()
            }
            "${info.versionName ?: "unknown"} ($code)"
        }.getOrDefault("unknown")
        deviceModel = listOf(Build.MANUFACTURER, Build.MODEL)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .ifBlank { "unknown" }
        androidVersion = "${Build.VERSION.RELEASE ?: "unknown"} " +
            "(API ${Build.VERSION.SDK_INT})"
        TraceCapture.init(
            context,
            "Streamora $appVersion $deviceModel Android $androidVersion",
        )
        setEnabled(optIn)
        if (!handlerInstalled) {
            handlerInstalled = true
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                // Always-on crash recording, independent of the
                // opt-in frame/event diagnostics switch.
                runCatching {
                    crashFile?.let { file ->
                        writeCrashReport(
                            file,
                            formatCrashReport(
                                error = error,
                                threadName = thread.name,
                                atMs = System.currentTimeMillis(),
                                appVersion = appVersion,
                                deviceModel = deviceModel,
                                androidVersion = androidVersion,
                            ),
                        )
                    }
                }
                previous?.uncaughtException(thread, error)
            }
        }
        pruneExpired()
        if (enabled) record("I", "app", "diagnostics_started")
    }

    fun setEnabled(value: Boolean) {
        enabled = value
        // Opting out drops the in-memory ring immediately.
        // The always-on crash report is separate: turning
        // frame/event diagnostics off never deletes it.
        // Only Delete report (or expiry) removes it.
        if (!value) synchronized(this) {
            entries.clear()
            frameDurationsMs.clear()
            frameSamples.clear()
        }
    }

    /** Record one rendered frame. Opt-in only; bounded ring,
     *  no screen/title/content data. Called off the main
     *  thread by MainActivity's FrameMetrics listener. */
    @Synchronized
    fun recordFrame(durationMs: Long) {
        recordFrame(durationMs, startup = false, phasesMs = null)
    }

    /** [phasesMs] keys are fixed phase names (input, anim,
     *  layout, draw, sync, issue, swap, gpu, unknown) with
     *  millisecond durations; only the largest phase of a
     *  janky frame is retained, never content. */
    @Synchronized
    fun recordFrame(
        durationMs: Long,
        startup: Boolean,
        phasesMs: Map<String, Long>?,
    ) {
        if (!enabled || durationMs < 0L) return
        val total = durationMs.coerceAtMost(10_000L)
        frameDurationsMs.addLast(total)
        while (frameDurationsMs.size > MAX_FRAMES) {
            frameDurationsMs.removeFirst()
        }
        val dominant = if (total > 16L && phasesMs != null) {
            phasesMs.maxByOrNull { it.value }?.key ?: "none"
        } else {
            "none"
        }
        frameSamples.addLast(FrameSample(total, startup, dominant))
        while (frameSamples.size > MAX_FRAMES) {
            frameSamples.removeFirst()
        }
    }

    /** Steady-state (post-startup) frame line: separates
     *  cold-start/catalog-load frames from scrolling jank
     *  and names the dominant pipeline phase of janky
     *  steady frames, so the next fix targets the real
     *  phase instead of the TOTAL_DURATION average. */
    @Synchronized
    fun framePhaseLine(): String {
        val steady = frameSamples.filter { !it.startup }
        val startup = frameSamples.filter { it.startup }
        fun stats(samples: List<FrameSample>): String {
            if (samples.isEmpty()) return "0 janky=0 p95Ms=0"
            val sorted = samples.map { it.totalMs }.sorted()
            val p95 = sorted[
                ((sorted.size * 95 + 99) / 100 - 1)
                    .coerceIn(0, sorted.lastIndex)
            ]
            return "${samples.size} " +
                "janky=${samples.count { it.totalMs > 16L }} " +
                "p95Ms=$p95"
        }
        val dominant = steady
            .filter { it.totalMs > 16L && it.dominantPhase != "none" }
            .groupingBy { it.dominantPhase }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .joinToString(" ") { "${it.key}=${it.value}" }
            .ifBlank { "none" }
        return "framesSteady=${stats(steady)} " +
            "framesStartup=${stats(startup)} " +
            "dominant[$dominant]"
    }

    @Synchronized
    fun frameStats(): FrameStats {
        val frames = frameDurationsMs.toList()
        if (frames.isEmpty()) return FrameStats(0, 0, 0L, emptyList())
        val sorted = frames.sorted()
        val p95Index = ((sorted.size * 95 + 99) / 100 - 1)
            .coerceIn(0, sorted.lastIndex)
        return FrameStats(
            total = frames.size,
            janky = frames.count { it > 16L },
            p95Ms = sorted[p95Index],
            recentMs = frames.takeLast(10),
        )
    }

    @Synchronized
    fun record(level: String, tag: String, message: String) {
        if (!enabled) return
        val safeTag = tag.lowercase().filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(40)
            .ifBlank { "event" }
        val safeMessage = AppLog.redact(message)
            .replace(Regex("""[^A-Za-z0-9_.\-:=/ ]"""), "_")
            .take(240)
        // Level whitelist: a raw first char could inject a fake
        // snapshot line (newline) or other control characters.
        val safeLevel = level.uppercase().firstOrNull()
            ?.takeIf { it in "DIWE" }?.toString() ?: "I"
        entries.addLast(Entry(System.currentTimeMillis(), safeLevel, safeTag, safeMessage))
        while (entries.size > MAX) entries.removeFirst()
    }

    fun event(code: String, count: Long = -1L, durationMs: Long = -1L) {
        if (!enabled) return
        // Structured codes only: anything that is not a plain
        // snake_case code (e.g. free text / a title) is dropped
        // to the generic code, never stored.
        val safeCode = code.lowercase().take(60)
            .takeIf { it.matches(Regex("[a-z][a-z0-9_-]*")) }
            ?: "event"
        val suffix = buildString {
            if (count >= 0) append(" count=").append(count)
            if (durationMs >= 0) append(" durationMs=").append(durationMs)
        }
        record("I", "event", safeCode + suffix)
    }

    @Synchronized
    fun snapshot(): List<Entry> = entries.toList()

    fun snapshotText(includePreviousCrash: Boolean = true): String = buildString {
        appendLine("Streamora diagnostics (local, redacted)")
        appendLine("enabled=$enabled entries=${snapshot().size}")
        appendLine(
            "ratings visible=" +
                IdentityMetadata.ratingVisibleRequests.get() +
                " forced=" +
                IdentityMetadata.ratingForcedRetries.get() +
                " ambiguous=" +
                IdentityMetadata.ratingAmbiguous.get() +
                " providerDetail=" +
                IdentityMetadata.ratingProviderDetail.get() +
                " resolved=" +
                IdentityMetadata.ratingResolved.get() +
                " posterHash=" +
                IdentityMetadata.ratingPosterHash.get() +
                " providerDetailFail=" +
                IdentityMetadata.ratingProviderDetailFail.get() +
                " providerDetailUnchanged=" +
                IdentityMetadata
                    .ratingProviderDetailUnchanged.get() +
                " providerDetailTimeout=" +
                IdentityMetadata
                    .ratingProviderDetailTimeout.get(),
        )
        appendLine(
            "perf " + PerformanceEngine.diagnosticsLine(),
        )
        val trace = TraceCapture.state.value
        appendLine(
            "trace active=${trace.active} " +
                "hasReport=${trace.hasReport} " +
                "reportFrames=${trace.reportFrames} " +
                "reportWorstMs=${trace.reportWorstMs}",
        )
        if (enabled) {
            val frames = frameStats()
            appendLine(
                "frames=${frames.total} jankyOver16ms=" +
                    "${frames.janky} p95Ms=${frames.p95Ms}",
            )
            appendLine(framePhaseLine())
        }
        snapshot().forEach { appendLine("${it.atMs} ${it.level}/${it.tag} ${it.message}") }
        if (includePreviousCrash) {
            pendingCrashReport()?.let { crash ->
                appendLine()
                appendLine(crash)
            }
        }
    }

    /** Clears opt-in frame/event samples only. The saved
     *  crash report has its own explicit Delete action. */
    fun clear() {
        synchronized(this) {
            entries.clear()
            frameDurationsMs.clear()
            frameSamples.clear()
        }
        TraceCapture.clear()
    }

    /** Newest saved crash report, or null. Always readable
     *  on the next successful open and in Settings, whether
     *  opt-in diagnostics is on or off. */
    fun pendingCrashReport(): String? =
        crashFile?.let { readCrashReport(it, System.currentTimeMillis()) }

    /** Crash sheet on open: only until Mohammed acts once
     *  (Not now/Share/Copy/dismiss). Report itself stays
     *  readable in Settings until Delete or a new crash. */
    fun unseenCrashReport(): String? =
        crashFile?.let {
            unseenCrashReport(it, System.currentTimeMillis())
        }

    fun markCrashReportSeen() {
        crashFile?.let { markCrashReportSeen(it) }
    }

    fun deleteCrashReport() {
        crashFile?.let { file ->
            runCatching { file.delete() }
            runCatching { File(file.path + ".tmp").delete() }
            runCatching { seenFile(file).delete() }
        }
    }

    fun seenFile(file: File): File = File(file.path + ".seen")

    private fun crashIdentity(file: File): String =
        runCatching {
            val text = file.readText()
            "${file.lastModified()}:${file.length()}:" +
                text.hashCode()
        }.getOrDefault("")

    fun unseenCrashReport(file: File, nowMs: Long): String? {
        val report = readCrashReport(file, nowMs) ?: return null
        val seen = runCatching {
            seenFile(file).takeIf { it.exists() }?.readText()
        }.getOrNull()
        return if (seen == crashIdentity(file)) null else report
    }

    fun markCrashReportSeen(file: File) {
        if (!file.exists()) return
        runCatching {
            seenFile(file).writeText(crashIdentity(file))
        }
    }

    fun writeCrashReport(file: File, text: String) {
        // A new crash is unseen again, even if the old
        // report was marked seen.
        runCatching { seenFile(file).delete() }
        val bounded = text.take(MAX_CRASH_CHARS)
        val temp = File(file.path + ".tmp")
        temp.writeText(bounded)
        if (!temp.renameTo(file)) {
            file.writeText(bounded)
            temp.delete()
        }
    }

    fun readCrashReport(file: File, nowMs: Long): String? {
        if (!file.exists()) return null
        if (nowMs - file.lastModified() >= RETENTION_MS) {
            runCatching { file.delete() }
            runCatching { seenFile(file).delete() }
            return null
        }
        val text = runCatching { file.readText() }.getOrDefault("")
        // Ignore the old weak opt-in format (exception name
        // only); it is not the approved report.
        if (!text.startsWith(CRASH_HEADER)) return null
        return redactSavedCrashReport(text).take(MAX_CRASH_CHARS)
    }

    fun formatCrashReport(
        error: Throwable,
        threadName: String,
        atMs: Long,
        appVersion: String,
        deviceModel: String,
        androidVersion: String,
    ): String = buildString {
        appendLine(CRASH_HEADER)
        appendLine("App version: ${safeMetadata(appVersion)}")
        appendLine("Crash time: ${LocalTimestamp.format(atMs)}")
        appendLine("Phone: ${safeMetadata(deviceModel)}")
        appendLine("Android: ${safeMetadata(androidVersion)}")
        appendLine("Thread: ${safeMetadata(threadName).take(120)}")
        appendLine()
        appendLine("Crash reason and code lines:")
        var current: Throwable? = error
        var depth = 0
        val seen = mutableSetOf<Throwable>()
        while (current != null && depth < MAX_CAUSES && seen.add(current)) {
            if (depth > 0) appendLine("Caused by:")
            appendLine(
                current.javaClass.name + ": " +
                    redactCrashText(
                        (current.message ?: "(no message)")
                            .take(4_000),
                    ).take(1_000),
            )
            current.stackTrace.take(MAX_FRAMES_PER_CAUSE).forEach { frame ->
                appendLine(
                    "    at ${frame.className}.${frame.methodName}" +
                        "(${frame.fileName ?: "Unknown Source"}:" +
                        "${frame.lineNumber})",
                )
            }
            if (current.stackTrace.size > MAX_FRAMES_PER_CAUSE) {
                appendLine(
                    "    ... ${current.stackTrace.size - MAX_FRAMES_PER_CAUSE} more lines",
                )
            }
            current.suppressed.take(3).forEach { suppressed ->
                appendLine(
                    "Suppressed: " + suppressed.javaClass.name +
                        ": " + redactCrashText(
                            (suppressed.message ?: "(no message)")
                                .take(2_000),
                        ).take(500),
                )
            }
            current = current.cause
            depth++
        }
        appendLine()
        appendLine(
            "Not included: password, username, server address, " +
                "watched titles, history, pairing codes.",
        )
        append("Saved on this phone only. Nothing was sent automatically.")
    }.take(MAX_CRASH_CHARS)
    // No final whole-report redaction: it would mangle dotted
    // code class names into [host] and destroy the exact code
    // lines. Messages/metadata above are redacted individually;
    // stack frames are class/method/file/line only.

    fun redactCrashText(raw: String): String =
        AppLog.redact(raw)
            .replace("[url]", "****")
            .replace("[host]", "****")
            .replace("[token]", "****")
            .replace("[credentials]", "****")
            .replace("[email]", "****")
            .replace("***", "****")


    /** Metadata (version/phone/Android/thread) is app/device
     *  facts, not user data: keep readable, strip anything
     *  that is not plain label characters. Generic redaction
     *  matched the "Phone:" label itself as a sensitive key
     *  and hid the manufacturer (v1.2.351 report). */
    fun safeMetadata(raw: String): String =
        raw.replace(Regex("""[^A-Za-z0-9 .()+\-]"""), " ")
            .replace(Regex("""\s+"""), " ").trim()
            .ifBlank { "unknown" }.take(120)

    /** Re-redact a saved report line by line. The saved text
     *  was already redacted at format time; whole-text
     *  redaction here treated dotted class names as hostnames
     *  and destroyed the exception class, first frame and
     *  the "code lines" label (v1.2.351 report). Stack lines
     *  and labels are preserved; only message/free text is
     *  redacted again. */
    fun redactSavedCrashReport(text: String): String =
        text.lineSequence().joinToString("\n") { line ->
            when {
                line.startsWith("    at ") -> line
                line.startsWith("    ...") -> line
                line == CRASH_HEADER -> line
                line.startsWith("Crash reason and code lines") -> line
                line.startsWith("Caused by:") -> line
                line.startsWith("Not included:") -> line
                line.startsWith("Saved on this phone") -> line
                line.startsWith("App version:") ||
                    line.startsWith("Crash time:") ||
                    line.startsWith("Phone:") ||
                    line.startsWith("Android:") ||
                    line.startsWith("Thread:") -> {
                    val label = line.substringBefore(":")
                    val value = line.substringAfter(":", "")
                    if (label == "Crash time") line
                    else "$label: ${safeMetadata(value)}"
                }
                line.contains(": ") &&
                    line.substringBefore(":")
                        .matches(Regex("""[\w$]+(?:\.[\w$]+)+""")) -> {
                    // Exception line: keep the class, redact
                    // only the message after it.
                    line.substringBefore(":") + ": " +
                        redactCrashText(line.substringAfter(": "))
                }
                line.startsWith("Suppressed: ") -> {
                    val rest = line.removePrefix("Suppressed: ")
                    if (rest.contains(": ")) {
                        "Suppressed: " + rest.substringBefore(":") +
                            ": " + redactCrashText(
                                rest.substringAfter(": "),
                            )
                    } else line
                }
                line.isBlank() -> line
                else -> redactCrashText(line)
            }
        }

    private fun pruneExpired() {
        crashFile?.takeIf { it.exists() && System.currentTimeMillis() - it.lastModified() >= RETENTION_MS }
            ?.let { runCatching { it.delete() } }
    }

    fun clearForTest() {
        clear()
        deleteCrashReport()
        enabled = false
    }
}


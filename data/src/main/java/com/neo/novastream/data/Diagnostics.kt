package com.neo.novastream.data

import android.content.Context
import java.io.File
import java.util.ArrayDeque

/** Opt-in, local-only diagnostics. Structured, bounded and redacted;
 * never stores URLs, credentials, hosts, titles or pairing codes. */
object Diagnostics {
    data class Entry(val atMs: Long, val level: String, val tag: String, val message: String)
    private const val MAX = 300
    private const val RETENTION_MS = 7L * 24 * 60 * 60 * 1000
    private val entries = ArrayDeque<Entry>()
    @Volatile private var crashFile: File? = null
    @Volatile var enabled: Boolean = false
        private set
    @Volatile private var handlerInstalled = false

    fun init(context: Context, optIn: Boolean = false) {
        crashFile = File(context.filesDir, "diagnostics-last-crash.txt")
        setEnabled(optIn)
        if (!handlerInstalled) {
            handlerInstalled = true
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                if (enabled) {
                    record("E", "crash", error.javaClass.simpleName)
                    runCatching { crashFile?.writeText(snapshotText(includePreviousCrash = false)) }
                }
                previous?.uncaughtException(thread, error)
            }
        }
        pruneExpired()
        if (enabled) record("I", "app", "diagnostics_started")
    }

    fun setEnabled(value: Boolean) {
        enabled = value
        // Opting out drops the in-memory ring immediately. The
        // crash file is NOT deleted here: init() runs before the
        // persisted opt-in is read, so deleting on every
        // setEnabled(false) would erase last session's crash
        // before settings load. It stays unreadable while
        // disabled (snapshotText gates on [enabled]), expires
        // after RETENTION_MS, and clear() deletes it explicitly
        // (the settings toggle-off path calls clear()).
        if (!value) synchronized(this) { entries.clear() }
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
        appendLine("Streamora diagnostics (opt-in, local, redacted)")
        appendLine("enabled=$enabled entries=${snapshot().size}")
        snapshot().forEach { appendLine("${it.atMs} ${it.level}/${it.tag} ${it.message}") }
        // Previous crash is opt-in data too: never surface it
        // while collection is off, even if the file still exists.
        if (includePreviousCrash && enabled) {
            crashFile?.takeIf { it.exists() && System.currentTimeMillis() - it.lastModified() < RETENTION_MS }
                ?.let { file ->
                    appendLine("previousCrash:")
                    appendLine(AppLog.redact(runCatching { file.readText() }.getOrDefault("")).take(4000))
                }
        }
    }

    fun clear() {
        synchronized(this) { entries.clear() }
        runCatching { crashFile?.delete() }
    }

    private fun pruneExpired() {
        crashFile?.takeIf { it.exists() && System.currentTimeMillis() - it.lastModified() >= RETENTION_MS }
            ?.let { runCatching { it.delete() } }
    }

    fun clearForTest() { clear(); enabled = false }
}

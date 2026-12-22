package com.neo.novastream.data

import android.content.Context
import java.io.File
import java.util.ArrayDeque

/** Safe, bounded diagnostics: redacted ring buffer + last-crash file.
 * Never stores URLs, credentials, pairing codes or stream paths. */
object Diagnostics {
    data class Entry(val atMs: Long, val level: String, val tag: String, val message: String)
    private const val MAX = 300
    private val entries = ArrayDeque<Entry>()
    @Volatile private var crashFile: File? = null

    fun init(context: Context) {
        crashFile = File(context.filesDir, "diagnostics-last-crash.txt")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            record("E", "crash", "${error.javaClass.simpleName}: ${error.message.orEmpty()}")
            runCatching {
                crashFile?.writeText(snapshotText())
            }
            previous?.uncaughtException(thread, error)
        }
        record("I", "app", "diagnostics started")
    }

    @Synchronized
    fun record(level: String, tag: String, message: String) {
        entries.addLast(Entry(System.currentTimeMillis(), level, tag.take(40), AppLog.redact(message).take(500)))
        while (entries.size > MAX) entries.removeFirst()
    }

    @Synchronized
    fun snapshot(): List<Entry> = entries.toList()

    fun snapshotText(): String = buildString {
        appendLine("Streamora diagnostics (safe/redacted)")
        snapshot().forEach { appendLine("${it.atMs} ${it.level}/${it.tag} ${it.message}") }
        crashFile?.takeIf { it.exists() }?.let {
            // Avoid recursively embedding the whole prior file repeatedly.
            appendLine("previousCrashFilePresent=true")
        }
    }

    fun clearForTest() { synchronized(this) { entries.clear() } }
}

package com.neo.novastream.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log

/**
 * Gated logging: debug builds only, never in the shipped release.
 *
 * Before Batch A, photo-resolution Log.i (person names + URLs)
 * and perf Log.d ran in release builds too. Now every log goes
 * through here: [init] enables it only for a debuggable build,
 * messages are built lazily (zero string cost when gated off,
 * so hot paths never pay for logging), and URLs/credentials are
 * redacted even in debug — Xtream URLs embed username/password
 * and must never reach logcat.
 */
object AppLog {

    @Volatile
    var enabled: Boolean = false
        private set

    fun init(context: Context) {
        enabled = (context.applicationInfo.flags and
            ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }

    /** Test/override hook; production code uses [init]. */
    fun setEnabledForTest(value: Boolean) {
        enabled = value
    }

    inline fun d(tag: String, message: () -> String) {
        if (enabled) Log.d(tag, redact(message()))
    }

    inline fun i(tag: String, message: () -> String) {
        if (enabled) Log.i(tag, redact(message()))
    }

    inline fun w(tag: String, message: () -> String) {
        val text = redact(message())
        Diagnostics.record("W", tag, text)
        if (enabled) Log.w(tag, text)
    }

    /** Strip URLs and user:pass@ authorities from any message. */
    fun redact(raw: String): String = raw
        .replace(Regex("""[a-zA-Z][a-zA-Z0-9+.-]*://\S+"""), "[url]")
        .replace(
            Regex("""(?i)/(live|movie|series|timeshift)/[^/\s]+/[^/\s]+/"""),
            "/$1/***/***/",
        )
        .replace(
            Regex(
                """(?i)\b(password|passwd|pass|token|auth|api[_-]?key|secret)""" +
                    """\s*[:=]\s*[^\s&,;]+""",
            ),
            "$1=***",
        )
        .replace(Regex("""\S+:\S+@"""), "[credentials]@")
}

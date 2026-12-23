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
        // Zero string cost when neither debug logging nor the
        // opt-in diagnostics ring is collecting.
        if (!enabled && !Diagnostics.enabled) return
        val text = redact(message())
        Diagnostics.record("W", tag, text)
        if (enabled) Log.w(tag, text)
    }

    // Precompiled: redact runs on every warning that reaches
    // the diagnostics ring, not just debug logcat.
    private val cookieHeaderRegex =
        Regex("""(?i)\b(set-cookie|cookie)\s*:\s*[^\n]*""")
    private val authSchemeRegex =
        Regex("""(?i)\b(bearer|basic)\s+[A-Za-z0-9._~+/=-]{4,}""")
    private val jwtRegex =
        Regex("""\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{4,}\.[A-Za-z0-9_-]{4,}\b""")
    private val urlRegex =
        Regex("""[a-zA-Z][a-zA-Z0-9+.-]*://\S+""")
    private val schemeRelativeRegex =
        Regex("""(?<![\w:])//[^\s"']+""")
    private val xtreamPathRegex = Regex(
        """(?i)/(live|movie|series|timeshift)/[^/\s"']+/[^/\s"']+(?=/|\s|$|["'])""",
    )
    private val credentialsAtRegex =
        Regex("""[^\s:@/]+:[^\s@/]+@""")
    private const val sensitiveKeys =
        "password|passwd|pwd|pass|access[_-]?token|refresh[_-]?token|" +
            "token|auth|api[_-]?key|client[_-]?secret|secret|username|user|" +
            "pairing[_-]?code|room[_-]?code|code|pin|cookie|session|" +
            "host|server|email|phone|title|query|search|channel|profile"
    private val quotedValueRegex = Regex(
        """(?i)["']?\b($sensitiveKeys)["']?\s*(?:[:=]|%3[da])\s*("[^"]*"|'[^']*')""",
    )
    private val keyValueRegex = Regex(
        """(?i)["']?\b($sensitiveKeys)["']?\s*(?:[:=]|%3[da])\s*["']?[^\s&,;"'}\]]+""",
    )
    private val spaceValueRegex = Regex(
        """(?i)\b(password|passwd|pairing code|room code|pin|code)""" +
            """\s+(?:is\s+)?[A-Za-z0-9][A-Za-z0-9-]{3,}""",
    )
    private val emailRegex =
        Regex("""\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b""")
    private val ipv4Regex =
        Regex("""\b\d{1,3}(?:\.\d{1,3}){3}(?::\d+)?\b""")
    // Bare IPv6/MAC only when a hex letter or "::" is present,
    // so plain times (12:30:45) survive.
    private val ipv6Regex = Regex(
        """\[[0-9a-fA-F:]+\](?::\d+)?""" +
            """|\b[0-9a-fA-F]{0,4}::[0-9a-fA-F:]+\b""" +
            """|\b[0-9a-fA-F]*[a-fA-F][0-9a-fA-F]*(?::[0-9a-fA-F]{0,4}){2,}\b""",
    )
    // Free-text values (titles/queries) run to the next
    // delimiter, spaces included: title=Avengers Doomsday.
    private val freeTextValueRegex = Regex(
        """(?i)["']?\b(title|query|search|channel|profile)["']?\s*(?:[:=]|%3[da])\s*[^\n,;}\]]+""",
    )
    private val hostRegex =
        Regex("""\b(?:[A-Za-z0-9-]+\.)+[A-Za-z]{2,}(?::\d+)?\b""")
    private val longSecretRegex =
        Regex("""\b[A-Fa-f0-9]{32,}\b|\b[A-Za-z0-9_-]{40,}\b""")

    /**
     * Strip URLs, hosts and credential-shaped values from any
     * message. Adversarial shapes covered: JSON-quoted keys and
     * values, URL-encoded separators (password%3D...), cookie
     * headers (whole line), bare Bearer/Basic/JWT, scheme-relative
     * URLs, Xtream paths with or without trailing slash, user:pass@
     * before the email rule can half-match it, IPv4/IPv6 hosts,
     * any dotted hostname (not just known TLDs), space-separated
     * "pin 1234" / "pairing code ABC123", and title/query/channel
     * values. A bare free-text title with no key is the caller's
     * responsibility — diagnostics callers pass structured codes.
     */
    fun redact(raw: String): String = raw
        .replace(cookieHeaderRegex, "$1=***")
        .replace(authSchemeRegex, "$1 ***")
        .replace(jwtRegex, "[token]")
        .replace(urlRegex, "[url]")
        .replace(schemeRelativeRegex, "[url]")
        .replace(xtreamPathRegex, "/$1/***/***")
        .replace(credentialsAtRegex, "[credentials]@")
        .replace(quotedValueRegex, "$1=***")
        .replace(freeTextValueRegex, "$1=***")
        .replace(keyValueRegex, "$1=***")
        .replace(spaceValueRegex, "$1 ***")
        .replace(emailRegex, "[email]")
        .replace(ipv4Regex, "[host]")
        .replace(ipv6Regex, "[host]")
        .replace(hostRegex, "[host]")
        .replace(longSecretRegex, "[token]")
}

package com.neo.novastream.data

/**
 * Credential-bearing URLs (M3U playlist URL, direct stream URLs)
 * encrypted at rest. Stored form: "enc:v1:<ciphertext>".
 *
 * Reads accept both forms, so legacy plaintext values keep working
 * and are rewritten encrypted by the migration in Store / on the
 * next save. Encryption failure keeps the plain value rather than
 * destroying the user's URL; the next save retries.
 */
object CredentialUrls {
    private const val PREFIX = "enc:v1:"

    fun isEncrypted(value: String): Boolean = value.startsWith(PREFIX)

    fun encrypt(
        value: String,
        encryptor: (String) -> String,
    ): String {
        if (value.isBlank() || isEncrypted(value)) return value
        val cipher = runCatching { encryptor(value) }.getOrNull()
        return if (cipher.isNullOrBlank()) value else PREFIX + cipher
    }

    fun decrypt(
        value: String,
        decryptor: (String) -> String,
    ): String {
        if (!isEncrypted(value)) return value
        return runCatching { decryptor(value.removePrefix(PREFIX)) }
            .getOrDefault("")
    }

    /** True when a stored JSON blob still holds a plain URL to migrate. */
    fun needsMigration(rawJson: String?, field: String): Boolean {
        if (rawJson.isNullOrBlank()) return false
        val pattern = Regex(
            "\"" + Regex.escape(field) + "\"\\s*:\\s*\"(https?|rtmps?|rtsp)://",
        )
        return pattern.containsMatchIn(rawJson)
    }

    fun encryptHeaders(
        headers: Map<String, String>,
        encryptor: (String) -> String,
    ): Map<String, String> =
        if (headers.isEmpty()) headers
        else headers.mapValues { (_, v) -> encrypt(v, encryptor) }

    fun decryptHeaders(
        headers: Map<String, String>,
        decryptor: (String) -> String,
    ): Map<String, String> =
        if (headers.isEmpty()) headers
        else headers.mapValues { (_, v) -> decrypt(v, decryptor) }

    private val xtreamPath = Regex(
        "/(live|movie|series|timeshift)/[^/\\s]+/[^/\\s]+/",
    )
    private val credParams = setOf(
        "username", "user", "password", "pass", "token", "auth",
        "api_key", "apikey", "key", "secret", "access_token",
    )

    fun hasCredentials(url: String): Boolean {
        if (url.isBlank()) return false
        val authority = url.substringAfter("://", "")
            .substringBefore('/').substringBefore('?')
        if ('@' in authority) return true
        if (xtreamPath.containsMatchIn(url)) return true
        val query = url.substringAfter('?', "")
        if (query.isBlank()) return false
        return query.split('&').any { pair ->
            pair.substringBefore('=').lowercase() in credParams
        }
    }

    /** Strip credentials for backup export / sharing. */
    fun redact(url: String): String {
        if (url.isBlank()) return url
        var out = url
        // userinfo
        out = out.replace(Regex("://[^/@\\s]+@"), "://")
        // Xtream /live/USER/PASS/ style paths
        out = out.replace(
            Regex("/(live|movie|series|timeshift)/[^/\\s]+/[^/\\s]+/"),
            "/$1/***/***/",
        )
        // fragment can carry tokens too
        out = out.substringBefore('#')
        // query values (any of them could be a token)
        val q = out.indexOf('?')
        if (q >= 0) {
            val base = out.substring(0, q)
            val params = out.substring(q + 1).split('&').map { pair ->
                val name = pair.substringBefore('=')
                if ('=' in pair) "$name=***" else pair
            }
            out = base + "?" + params.joinToString("&")
        }
        return out
    }
}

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

    private val streamExts = setOf(
        "ts", "m3u8", "mp4", "mkv", "avi", "mov", "mpd",
        "flv", "wmv", "webm",
    )

    /** Path segments of [url] (no scheme/authority/query). */
    private fun pathSegments(url: String): List<String> {
        val afterScheme = url.substringAfter("://", "")
        if (afterScheme.isEmpty()) return emptyList()
        val path = afterScheme.substringAfter('/', "")
            .substringBefore('?').substringBefore('#')
        return path.split('/').filter { it.isNotBlank() }
    }

    /**
     * Bare Xtream shape `/USER/PASS/id.ext` (batch2 cast
     * safety): some providers/M3U entries omit the
     * /live|movie|series/ type segment (Catchup.xcUrl accepts
     * exactly this form), so the login sat in the path while
     * every guard that only knew the typed shape cleared it —
     * Chromecast could send it direct and sync could persist
     * it as artwork. Recognised by the tail: two credential
     * segments in front of a numeric stream id (stream
     * extension or none), with any provider prefix before
     * them. A plain `/folder/movie.mp4` (non-numeric name,
     * one folder) is not flagged.
     */
    fun isBareXtreamPath(url: String): Boolean {
        val segments = pathSegments(url)
        if (segments.size < 3) return false
        val file = segments.last()
        val stem = file.substringBeforeLast('.', file)
        val ext = file.substringAfterLast('.', "")
            .lowercase()
        if (stem.isEmpty() || !stem.all { it.isDigit() }) {
            return false
        }
        return ext.isEmpty() || ext in streamExts
    }

    fun hasCredentials(url: String): Boolean {
        if (url.isBlank()) return false
        val authority = url.substringAfter("://", "")
            .substringBefore('/').substringBefore('?')
        if ('@' in authority) return true
        if (xtreamPath.containsMatchIn(url)) return true
        if (isBareXtreamPath(url)) return true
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
        // Bare /USER/PASS/id.ext: mask the two segments in
        // front of the numeric stream id, keep any prefix.
        if (isBareXtreamPath(out)) {
            val head = out.substringBefore('?')
                .substringBefore('#')
            val tail = out.removePrefix(head)
            val schemeEnd = head.indexOf("://")
            val pathStart = if (schemeEnd >= 0) {
                head.indexOf('/', schemeEnd + 3)
            } else {
                -1
            }
            if (pathStart >= 0) {
                val segments = head.substring(pathStart + 1)
                    .split('/').filter { it.isNotBlank() }
                val masked = segments.dropLast(3) +
                    listOf("***", "***", segments.last())
                out = head.substring(0, pathStart) + "/" +
                    masked.joinToString("/") + tail
            }
        }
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

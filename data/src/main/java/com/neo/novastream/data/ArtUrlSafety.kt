package com.neo.novastream.data

/**
 * Art-URL safety (audit1 #32/#33): provider/metadata art URLs
 * are untrusted input. Three rules, all pure and unit-tested:
 *
 *  - Host identity is parsed from the URI authority, never a
 *    substring search: "https://evil.example/image.tmdb.org/…"
 *    is not TMDB art, and "https://image.tmdb.org.evil.example"
 *    is not either.
 *  - Credentialed art (userinfo, Xtream /movie/user/pass/
 *    paths, token/password query params) is never persisted
 *    in an art record and never painted through Coil (whose
 *    disk-cache key would store the credential). The record
 *    resolves canonical art instead; a provider-miss record
 *    with only credentialed art stores blank paths.
 *  - Private/loopback/link-local art hosts are rejected, so
 *    a hostile catalog/metadata answer cannot make the image
 *    loader probe the home LAN. Public provider art (the
 *    normal Xtream case) is untouched.
 */
object ArtUrlSafety {

    /** Lowercase host of an http(s) URL, "" when unparseable.
     *  Strips userinfo, port, IPv6 brackets and a trailing dot. */
    fun hostOf(url: String): String {
        val schemeEnd = url.indexOf("://")
        if (schemeEnd < 0) return ""
        val scheme = url.substring(0, schemeEnd).lowercase()
        if (scheme != "http" && scheme != "https") return ""
        var authority = url.substring(schemeEnd + 3)
            .substringBefore('/').substringBefore('?')
            .substringBefore('#')
        if ('@' in authority) {
            authority = authority.substringAfterLast('@')
        }
        val host = if (authority.startsWith("[")) {
            authority.substringBefore(']').removePrefix("[")
        } else {
            authority.substringBefore(':')
        }
        return host.trim().lowercase().removeSuffix(".")
    }

    fun isTmdbImageHost(url: String): Boolean =
        hostOf(url) == "image.tmdb.org"

    /** True for loopback/private/link-local IP literals and
     *  local names. Public hostnames return false even when
     *  they would resolve privately (no DNS on this path). */
    fun isPrivateOrLocalHost(host: String): Boolean {
        val h = host.trim().lowercase().removeSuffix(".")
        if (h.isEmpty()) return true
        if (h == "localhost" || h.endsWith(".localhost") ||
            h.endsWith(".local") || h.endsWith(".internal") ||
            h.endsWith(".home.arpa")
        ) {
            return true
        }
        if (':' in h) {
            // IPv6 literal: loopback, link-local fe80::/10,
            // unique-local fc00::/7, unspecified.
            val first = h.substringBefore(':')
            if (h == "::1" || h == "::") return true
            val head = first.toIntOrNull(16) ?: return false
            return head in 0xfe80..0xfebf || head in 0xfc00..0xfdff
        }
        val parts = h.split('.')
        if (parts.size == 4 && parts.all { p ->
                p.isNotEmpty() && p.all { it.isDigit() }
            }
        ) {
            val octets = parts.map { it.toIntOrNull() ?: return false }
            if (octets.any { it !in 0..255 }) return false
            val (a, b) = octets[0] to octets[1]
            return a == 0 || a == 10 || a == 127 ||
                (a == 172 && b in 16..31) ||
                (a == 192 && b == 168) ||
                (a == 169 && b == 254) ||
                (a == 100 && b in 64..127) ||
                a >= 224
        }
        // Single-label names only resolve via local search
        // domains / mDNS — intranet, not public art hosts.
        return '.' !in h
    }

    fun isPrivateOrLocalUrl(url: String): Boolean {
        val host = hostOf(url)
        return host.isEmpty() || isPrivateOrLocalHost(host)
    }

    /** Credential-bearing art URL (see CredentialUrls). */
    fun isCredentialed(url: String): Boolean =
        CredentialUrls.hasCredentials(url)

    /**
     * The form of [url] that may be persisted in an art
     * record / logo cache and painted via Coil: the URL
     * itself when it is a public, credential-free http(s)
     * URL, "" otherwise. TMDB file paths ("/abc.jpg") are
     * not URLs and pass through for the caller to keep.
     */
    fun safeArtUrl(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("/")) return trimmed
        if (hostOf(trimmed).isEmpty()) return ""
        if (isCredentialed(trimmed)) return ""
        if (isPrivateOrLocalUrl(trimmed)) return ""
        return trimmed
    }

    /**
     * Coil cache-header policy (audit1 #32): art URLs are
     * picture-hash keyed, so ordinary expiry headers may be
     * stripped to keep the disk cache useful — but an
     * explicit no-store/no-cache/private directive is the
     * origin saying "do not retain this", and stripping it
     * cached poisoned/private responses. Those are kept.
     */
    fun mayStripCacheHeaders(
        cacheControl: String?,
        pragma: String?,
    ): Boolean {
        val directives = listOfNotNull(cacheControl, pragma)
            .joinToString(",").lowercase()
        return "no-store" !in directives &&
            "no-cache" !in directives &&
            "private" !in directives
    }
}

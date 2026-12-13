package com.neo.novastream.data

/**
 * Safe diagnostics for a login/test response that is HTML instead of Xtream
 * JSON. Only response metadata and a sanitized page title are retained:
 * never the request path/query, username, password, or entered server URL.
 */
data class LoginDiagnostic(
    val httpCode: Int,
    val contentType: String,
    val finalHost: String,
    val redirectCount: Int,
    val serverHeader: String,
    val cloudflareRayPresent: Boolean,
    val htmlTitle: String,
    val firstCharClass: String,
    val classification: String,
    val guidance: String,
) {
    fun summary(): String = buildString {
        append("Likely cause: ").append(classification).append(". ")
        append(guidance)
        append(" Details: HTTP ").append(httpCode)
        append(", content-type ").append(contentType.ifBlank { "unknown" })
        append(", final host ").append(finalHost.ifBlank { "unknown" })
        append(", redirects ").append(redirectCount)
        if (htmlTitle.isNotBlank()) append(", page title \"").append(htmlTitle).append('"')
        append('.')
    }

    fun copyableDetails(appVersion: String, userAgentPreset: String): String = buildString {
        appendLine("Streamora login diagnostic")
        appendLine("App version: ${appVersion.ifBlank { "unknown" }}")
        appendLine("User-agent preset: ${userAgentPreset.ifBlank { "unknown" }}")
        appendLine("HTTP code: $httpCode")
        appendLine("Content-Type: ${contentType.ifBlank { "unknown" }}")
        appendLine("Final host: ${finalHost.ifBlank { "unknown" }}")
        appendLine("Redirects: $redirectCount")
        appendLine("Server header: ${serverHeader.ifBlank { "not provided" }}")
        appendLine("Cloudflare ray present: $cloudflareRayPresent")
        appendLine("HTML title: ${htmlTitle.ifBlank { "not provided" }}")
        appendLine("Response starts with: $firstCharClass")
        appendLine("Likely cause: $classification")
        append("Guidance: $guidance")
    }
}

class LoginHtmlException(
    message: String,
    val diagnostic: LoginDiagnostic,
) : ApiException(message)

object LoginDiagnostics {
    private val titleRegex = Regex("(?is)<title[^>]*>(.*?)</title>")
    private val tagRegex = Regex("(?s)<[^>]+>")
    private val whitespaceRegex = Regex("\\s+")
    private val urlRegex = Regex("(?i)https?://\\S+")

    fun isHtml(contentType: String?, body: String): Boolean {
        val trimmed = body.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        return contentType?.contains("text/html", ignoreCase = true) == true ||
            trimmed.startsWith("<!doctype html", ignoreCase = true) ||
            trimmed.startsWith("<html", ignoreCase = true) ||
            (trimmed.startsWith("<") && titleRegex.containsMatchIn(trimmed.take(16_384)))
    }

    fun sanitizeTitle(body: String, secrets: Collection<String> = emptyList()): String {
        val raw = titleRegex.find(body.take(65_536))?.groupValues?.getOrNull(1) ?: return ""
        var title = raw
            .replace(tagRegex, " ")
            .replace("&amp;", "&", ignoreCase = true)
            .replace("&lt;", "<", ignoreCase = true)
            .replace("&gt;", ">", ignoreCase = true)
            .replace("&quot;", "\"", ignoreCase = true)
            .replace("&#39;", "'", ignoreCase = true)
            .replace("&nbsp;", " ", ignoreCase = true)
            .replace(urlRegex, "[url removed]")
        for (secret in secrets) {
            if (secret.isNotBlank()) title = title.replace(secret, "[removed]", ignoreCase = true)
        }
        // Drop anything query-like a hostile/odd page put in its title.
        title = title.substringBefore('?')
        return title.replace(whitespaceRegex, " ").trim()
            .filter { !it.isISOControl() }
            .take(80)
            .trim()
    }

    fun classify(
        httpCode: Int,
        contentType: String,
        serverHeader: String,
        cloudflareRayPresent: Boolean,
        htmlTitle: String,
        body: String,
    ): Pair<String, String> {
        val haystack = (htmlTitle + "\n" + body.take(16_384)).lowercase()
        val server = serverHeader.lowercase()
        return when {
            cloudflareRayPresent || "cloudflare" in server ||
                "attention required" in haystack || "just a moment" in haystack ||
                "checking your browser" in haystack || "cf-chl" in haystack ->
                "Cloudflare/WAF challenge or block page" to
                    "Try the same Wi-Fi as a working phone, turn off VPN/private DNS, update Streamora, then retry with another user-agent preset."
            listOf(
                "captive portal", "hotspot login", "wifi login", "wi-fi login",
                "sign in to this network", "connect to the internet",
            ).any { it in haystack } ->
                "captive portal / network sign-in page" to
                    "Finish the Wi-Fi sign-in in a browser, or switch network, then test again."
            listOf(
                "access denied", "blocked by", "website blocked", "site blocked",
                "forbidden by", "internet filtering", "isp block",
            ).any { it in haystack } ->
                "ISP/network block page" to
                    "Try the same Wi-Fi as a working phone or mobile data; turn off VPN, ad-block DNS and private DNS, then test again."
            listOf(
                "domain is parked", "parked domain", "domain for sale",
                "default web site page", "apache2 ubuntu default page",
                "welcome to nginx", "index of /",
            ).any { it in haystack } ->
                "parked/default-host page (wrong host or port may reach a different site)" to
                    "Compare only the server host/port with the working profile, update Streamora, and test on the same Wi-Fi."
            listOf("xtream", "player_api", "iptv panel", "client area", "login panel")
                .any { it in haystack } ->
                "provider panel/landing page instead of the Xtream API" to
                    "Check the server host/port, try the same Wi-Fi as a working phone, and retry with another user-agent preset."
            httpCode in 301..399 ->
                "redirect to an HTML page" to
                    "Check the server host/port and whether the provider changed address; try the same Wi-Fi and update Streamora."
            else ->
                "HTML page instead of Xtream JSON (network, provider filter, or wrong host)" to
                    "Try the same Wi-Fi as a working phone, turn off VPN/private DNS, update Streamora, then retry with another user-agent preset."
        }
    }

    fun fromResponse(
        httpCode: Int,
        contentType: String?,
        finalHost: String,
        redirectCount: Int,
        serverHeader: String?,
        cloudflareRayPresent: Boolean,
        body: String,
        firstCharClass: String,
        secrets: Collection<String> = emptyList(),
    ): LoginDiagnostic {
        val safeContentType = contentType.orEmpty()
            .substringBefore(';').trim().take(80)
        val safeServer = serverHeader.orEmpty()
            .replace(urlRegex, "[url removed]")
            .replace(whitespaceRegex, " ").trim().take(80)
        val title = sanitizeTitle(body, secrets)
        val (classification, guidance) = classify(
            httpCode = httpCode,
            contentType = safeContentType,
            serverHeader = safeServer,
            cloudflareRayPresent = cloudflareRayPresent,
            htmlTitle = title,
            body = body,
        )
        return LoginDiagnostic(
            httpCode = httpCode,
            contentType = safeContentType,
            finalHost = finalHost.take(255),
            redirectCount = redirectCount.coerceAtLeast(0),
            serverHeader = safeServer,
            cloudflareRayPresent = cloudflareRayPresent,
            htmlTitle = title,
            firstCharClass = firstCharClass,
            classification = classification,
            guidance = guidance,
        )
    }

    /** Alternate preset offered after an HTML failure; never Custom. */
    fun alternatePreset(currentPreset: String): String =
        listOf("VLC", "ExoPlayer", "Smart TV", "Streamora")
            .firstOrNull { !it.equals(currentPreset, ignoreCase = true) } ?: "VLC"

    fun passwordWhitespaceWarning(password: String): String? =
        if (password.isNotEmpty() && password != password.trim()) {
            "Warning: password starts or ends with a space. Remove it if it was pasted by mistake."
        } else null
}

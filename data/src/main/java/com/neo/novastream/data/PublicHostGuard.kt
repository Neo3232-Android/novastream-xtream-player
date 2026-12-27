package com.neo.novastream.data

import java.net.InetAddress
import java.net.URI

/**
 * SSRF guard for URLs that arrive from a third-party payload
 * (subtitle download_url, trailer stream URLs — audit2
 * #33/#34). Those hosts have no business being on the LAN:
 * an "https://192.168.1.1/…" subtitle/trailer URL is a probe
 * of the home network from inside the app, not content.
 *
 * Two layers, because parsers must stay pure/fast:
 *  - [isPublicHttpsUrlLiteral]: scheme + host shape only,
 *    IP literals (every inet_aton spelling) judged without
 *    DNS. Safe inside parse functions.
 *  - [isPublicHttpsUrl]: additionally resolves hostnames
 *    and rejects when ANY answer is private/reserved
 *    (DNS rebinding). Blocking DNS — call on IO, before
 *    the actual fetch/probe. Resolution failure fails
 *    closed; the fetch would fail anyway.
 * Honest limit: check-then-connect still races a rebinding
 * resolver with a sub-second TTL.
 */
object PublicHostGuard {

    fun isPublicHttpsUrlLiteral(url: String): Boolean {
        val parsed = runCatching { URI(url.trim()) }.getOrNull()
            ?: return false
        if (!parsed.scheme.equals("https", ignoreCase = true)) {
            return false
        }
        if (parsed.userInfo != null) return false
        if (parsed.port != -1 && parsed.port != 443) return false
        val host = parsed.host?.lowercase()?.trimEnd('.')
            ?: return false
        return isPublicHostLiteral(host)
    }

    /** Host-only literal check (no DNS). */
    fun isPublicHostLiteral(host: String): Boolean {
        val h = host.trim().lowercase().trimEnd('.')
            .removeSurrounding("[", "]")
        if (h.isBlank()) return false
        if (h == "localhost" || h.endsWith(".localhost") ||
            h.endsWith(".local") || h.endsWith(".internal") ||
            h.endsWith(".home.arpa")
        ) {
            return false
        }
        val ip = parseIpLiteral(h)
        if (ip != null) return !isPrivateOrReservedAddress(ip)
        // A host that looks like a broken IP literal (all
        // numeric parts) must not fall through to DNS, where
        // a resolver might still interpret it as an address.
        if (h.split('.').all { part ->
                part.isNotEmpty() && part.all { it.isDigit() }
            }
        ) {
            return false
        }
        if ('%' in h) return false
        return true
    }

    /**
     * Full check incl. DNS. [resolver] injectable for tests;
     * returns address bytes per answer.
     */
    fun isPublicHttpsUrl(
        url: String,
        resolver: (String) -> List<ByteArray> = ::resolve,
    ): Boolean {
        if (!isPublicHttpsUrlLiteral(url)) return false
        val host = runCatching { URI(url.trim()).host }
            .getOrNull()?.lowercase()?.trimEnd('.')
            ?: return false
        if (parseIpLiteral(host) != null) return true
        val addresses = resolver(host)
        if (addresses.isEmpty()) return false
        return addresses.none { isPrivateOrReservedAddress(it) }
    }

    private fun resolve(host: String): List<ByteArray> =
        runCatching {
            InetAddress.getAllByName(host).map { it.address }
        }.getOrDefault(emptyList())

    /**
     * Parse an IP literal in every form inet_aton/OkHttp
     * accept (audit #23): dotted quad, short forms
     * (127.1), single decimal/hex integer (2130706433,
     * 0x7f000001), octal parts (0177.0.0.1), trailing dot,
     * and IPv6 incl. ::ffff:a.b.c.d. Returns address bytes
     * (4 or 16), or null when [host] is not an IP literal
     * (i.e. it is a hostname needing DNS). Pure, tested.
     */
    fun parseIpLiteral(host: String): ByteArray? {
        var h = host.trim().lowercase()
        if (h.startsWith("[") && h.endsWith("]")) {
            h = h.substring(1, h.length - 1)
        }
        // IPv6 zone id (fe80::1%25wlan0 / %wlan0).
        val zone = h.indexOf('%')
        if (zone >= 0) {
            if (':' !in h) return null
            h = h.substring(0, zone)
        }
        if (':' in h) {
            // Valid IPv6 literal: getByName parses without DNS.
            val addr = runCatching {
                InetAddress.getByName(h)
            }.getOrNull() ?: return null
            // Reject anything the parser treated as a name.
            return addr.address.takeIf {
                it.size == 16 || it.size == 4
            }
        }
        if (h.endsWith(".")) h = h.dropLast(1)
        if (h.isEmpty()) return null
        val parts = h.split('.')
        if (parts.size > 4) return null
        val values = LongArray(parts.size)
        for ((index, part) in parts.withIndex()) {
            if (part.isEmpty()) return null
            val value = when {
                part.startsWith("0x") ->
                    part.drop(2).takeIf { it.isNotEmpty() }
                        ?.toLongOrNull(16)
                part.length > 1 && part.startsWith("0") ->
                    part.toLongOrNull(8)
                else -> part.toLongOrNull(10)
            } ?: return null
            if (value < 0L) return null
            values[index] = value
        }
        // inet_aton: leading parts are single bytes, the last
        // part fills the remaining bytes.
        for (i in 0 until values.size - 1) {
            if (values[i] > 255L) return null
        }
        val lastMax = 1L shl (8 * (5 - values.size))
        if (values.last() >= lastMax) return null
        val bytes = ByteArray(4)
        for (i in 0 until values.size - 1) {
            bytes[i] = values[i].toByte()
        }
        var last = values.last()
        for (i in 3 downTo values.size - 1) {
            bytes[i] = (last and 0xFFL).toByte()
            last = last shr 8
        }
        return bytes
    }

    /**
     * True when address [bytes] is loopback/private/link-local/
     * CGNAT/multicast/reserved/documentation — anything that
     * is not a normal public unicast address (audit #23).
     * IPv4-mapped/NAT64 IPv6 unwraps to its IPv4. Pure.
     */
    fun isPrivateOrReservedAddress(bytes: ByteArray): Boolean {
        fun u(index: Int): Int = bytes[index].toInt() and 0xFF
        return when (bytes.size) {
            4 -> when {
                u(0) == 0 || u(0) == 10 || u(0) == 127 -> true
                u(0) == 100 && u(1) in 64..127 -> true
                u(0) == 169 && u(1) == 254 -> true
                u(0) == 172 && u(1) in 16..31 -> true
                u(0) == 192 && u(1) == 0 && u(2) == 0 -> true
                u(0) == 192 && u(1) == 0 && u(2) == 2 -> true
                u(0) == 192 && u(1) == 168 -> true
                u(0) == 198 && u(1) in 18..19 -> true
                u(0) == 198 && u(1) == 51 && u(2) == 100 -> true
                u(0) == 203 && u(1) == 0 && u(2) == 113 -> true
                u(0) >= 224 -> true
                else -> false
            }
            16 -> when {
                // :: and ::1
                bytes.all { it == 0.toByte() } -> true
                bytes.dropLast(1).all { it == 0.toByte() } &&
                    u(15) == 1 -> true
                // ::ffff:a.b.c.d mapped
                bytes.take(10).all { it == 0.toByte() } &&
                    u(10) == 0xFF && u(11) == 0xFF ->
                    isPrivateOrReservedAddress(
                        bytes.copyOfRange(12, 16),
                    )
                // 64:ff9b::/96 NAT64 embeds the IPv4
                u(0) == 0x00 && u(1) == 0x64 && u(2) == 0xFF &&
                    u(3) == 0x9B &&
                    bytes.copyOfRange(4, 12)
                        .all { it == 0.toByte() } ->
                    isPrivateOrReservedAddress(
                        bytes.copyOfRange(12, 16),
                    )
                u(0) == 0x01 && u(1) == 0x00 -> true // 100::/64
                u(0) == 0x20 && u(1) == 0x01 && u(2) == 0x0D &&
                    u(3) == 0xB8 -> true // documentation
                u(0) and 0xFE == 0xFC -> true // fc00::/7 ULA
                u(0) == 0xFE && u(1) and 0xC0 == 0x80 -> true
                u(0) == 0xFF -> true // multicast
                else -> false
            }
            else -> true
        }
    }
}

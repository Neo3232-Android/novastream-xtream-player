package com.neo.novastream.player

import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Remembered TV (Mohammed, 2026-12-25): his router uses separate
 * Wi-Fi names for 2.4GHz and 5GHz, and SSDP multicast search
 * often cannot cross bands, so a TV found once must stay
 * castable by direct unicast control to its remembered address
 * -- phone on either band, TV on either band. Discovery remains
 * a fallback that refreshes the remembered address when the
 * TV's IP changes. No stream credentials are ever stored here:
 * only the TV's own LAN identity and control URLs.
 */
object RememberedTv {

    private const val MIN_FIELDS = 3
    private const val FIELD_RENDERING = 3
    private const val FIELD_MANUFACTURER = 4
    private const val FIELD_CONNECTION = 5
    private const val FIELD_UDN = 6
    private const val IPV4_PARTS = 4
    private const val MAX_OCTET = 255


    /** Encode a device for storage; pure and unit-tested. */
    fun encode(device: Dlna.Device): String = listOf(
        device.name,
        device.location,
        device.avTransportUrl,
        device.renderingControlUrl,
        device.manufacturer,
        device.connectionManagerUrl,
        device.udn,
    ).joinToString("\n") { URLEncoder.encode(it, "UTF-8") }

    /** Decode a stored device; null when absent/corrupt/unsafe. */
    fun decode(raw: String): Dlna.Device? {
        if (raw.isBlank()) return null
        val parts = raw.split("\n").map {
            runCatching { URLDecoder.decode(it, "UTF-8") }
                .getOrDefault("")
        }
        if (parts.size < MIN_FIELDS) return null
        val device = Dlna.Device(
            name = parts[0].ifBlank { "DLNA TV" },
            location = parts[1],
            avTransportUrl = parts[2],
            renderingControlUrl = parts.getOrElse(FIELD_RENDERING) { "" },
            manufacturer = parts.getOrElse(FIELD_MANUFACTURER) { "" },
            connectionManagerUrl = parts.getOrElse(FIELD_CONNECTION) { "" },
            udn = parts.getOrElse(FIELD_UDN) { "" },
        )
        // A remembered TV is a LAN device; never resurrect a
        // public control URL from storage.
        if (!Dlna.isPrivateLanUrl(device.avTransportUrl)) return null
        return device
    }

    /**
     * Same physical TV? UDN wins when both sides have one (it
     * survives IP changes); otherwise same control host, or
     * same name + manufacturer.
     */
    fun isSameTv(a: Dlna.Device, b: Dlna.Device): Boolean = when {
        a.udn.isNotBlank() && b.udn.isNotBlank() ->
            a.udn.equals(b.udn, ignoreCase = true)
        hostOf(a.avTransportUrl).isNotBlank() &&
            hostOf(a.avTransportUrl) == hostOf(b.avTransportUrl) -> true
        else -> a.name.equals(b.name, ignoreCase = true) &&
            a.manufacturer.isNotBlank() &&
            a.manufacturer.equals(b.manufacturer, ignoreCase = true)
    }

    /**
     * Discovery refresh: when search finds the remembered TV at
     * a new address, the fresh device replaces the stored one.
     * Returns the device to keep remembered, or null to keep
     * the old one untouched.
     */
    fun refreshed(
        remembered: Dlna.Device?,
        discovered: List<Dlna.Device>,
    ): Dlna.Device? {
        if (remembered == null) return null
        val fresh = discovered.firstOrNull { isSameTv(remembered, it) }
            ?: return null
        return if (fresh == remembered) null else fresh
    }

    fun hostOf(url: String): String =
        runCatching { URL(url).host.orEmpty() }.getOrDefault("")

    /**
     * Validate a manually typed TV address. Accepts a private
     * IPv4 address or a .local name, with optional scheme, port
     * or path pasted around it. Returns the bare host, or null.
     */
    fun validateAddress(input: String): String? {
        var host = input.trim().lowercase()
        if (host.isBlank()) return null
        host = host.removePrefix("http://").removePrefix("https://")
        host = host.substringBefore('/').substringBefore('?')
        host = host.substringBefore(':').trim().trimEnd('.')
        if (host.isBlank() || host.contains(' ')) return null
        val isIpv4 = host.split('.').let { parts ->
            parts.size == IPV4_PARTS && parts.all {
                it.isNotEmpty() && it.all(Char::isDigit) &&
                    (it.toIntOrNull() ?: -1) in 0..MAX_OCTET
            }
        }
        return when {
            isIpv4 && Dlna.isPrivateLanUrl("http://$host/") -> host
            host.endsWith(".local") &&
                host.removeSuffix(".local").isNotBlank() -> host
            else -> null
        }
    }

    /**
     * Description URLs to probe for a manually entered address,
     * after unicast SSDP: Samsung renderers commonly answer on
     * 9197/dmr or 7676, other DLNA TVs on 49152-ish paths.
     */
    fun manualCandidateUrls(host: String): List<String> = listOf(
        "http://$host:9197/dmr",
        "http://$host:7676/smp_2_",
        "http://$host:7676/dmr",
        "http://$host:49152/description.xml",
        "http://$host:49153/description.xml",
        "http://$host:8080/description.xml",
    )

    /** Plain reachability outcome, one flag per preview step. */
    data class CheckResult(
        val found: Boolean,
        val commands: Boolean,
        val fetch: Boolean,
    ) {
        val allGood: Boolean get() = found && commands && fetch

        /** Plain guidance for the first failing step, or "". */
        fun guidance(): String = when {
            !found -> "Can't find your TV at that address. " +
                "Check the address on the TV and that the TV is on."
            !commands -> "Found your TV, but commands can't reach " +
                "it. Your router may be blocking devices from " +
                "talking to each other."
            !fetch -> "Your router may separate 2.4GHz and 5GHz, " +
                "or AP / client isolation is on. Turn isolation " +
                "off and allow both bands to talk to each other, " +
                "then check again. Streamora can't override " +
                "router isolation."
            else -> "All good — ready to cast."
        }
    }

    /** Pure decision used by the real check and by fake tests. */
    fun checkResult(
        found: Boolean,
        commands: Boolean,
        fetch: Boolean,
    ): CheckResult = CheckResult(
        found = found,
        commands = found && commands,
        fetch = found && commands && fetch,
    )

}

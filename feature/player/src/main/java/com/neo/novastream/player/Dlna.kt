package com.neo.novastream.player

import android.content.Context
import android.net.wifi.WifiManager
import com.neo.novastream.data.StreamFormat
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * DLNA / UPnP AV casting (v1.2.63) for Samsung and other DLNA TVs.
 * Real SSDP discovery + AVTransport/RenderingControl SOAP control:
 * play/pause/stop/seek/volume, title/poster DIDL metadata, position
 * read-back for resuming locally. The TV fetches the stream itself,
 * so format/CORS/header limits are stated honestly in the UI.
 * No credentials are logged; the stream URL goes only to the TV the
 * user selected, which is required for DLNA playback.
 */
object Dlna {

    /**
     * Finite length a live TS cast advertises (v1.2.243).
     * Samsung renderers HEAD before GET and treat a
     * Content-Length of 0 (what the relay answered for an
     * endless live stream) as an empty stream, then show
     * their error dialog; endless chunked bodies are also
     * refused. A live cast must look like a file: plausible
     * length under 2^31 (signed 32-bit firmware math),
     * aligned to 188-byte TS packets, Accept-Ranges: bytes.
     * When the advertised length is exhausted the TV
     * re-requests and the relay serves the live edge again.
     */
    const val LIVE_DLNA_LENGTH: Long = 188L * 11_420_000L
    const val LIVE_DLNA_DURATION_MS: Long = 4L * 60L * 60L * 1000L
    private const val SINK_LOG_CHARS = 90
    private const val LIVE_FLOW_BYTES = 65_536L
    private const val CAST_SETTLE_MS = 150L
    private const val CAST_POLL_MS = 300L
    private const val CAST_POLL_TRIES = 24
    private const val LIVE_RETRY_DELAY_MS = 1_200L
    private const val PROBE_TIMEOUT_MS = 900

    /** Protocol dialect that last worked per TV (control URL),
     *  tried first next cast: no variant guessing, no error
     *  dialog flash, faster start (v1.2.244). */
    private val learnedLiveProtocol =
        mutableMapOf<String, String>()

    data class Device(
        val name: String,
        val location: String,
        val avTransportUrl: String,
        val renderingControlUrl: String = "",
        val manufacturer: String = "",
        val connectionManagerUrl: String = "",
        val udn: String = "",
    )

    fun ssdpSearchRequest(): String = buildString {
        append("M-SEARCH * HTTP/1.1\r\n")
        append("HOST: 239.255.255.250:1900\r\n")
        append("MAN: \"ssdp:discover\"\r\n")
        append("MX: 2\r\n")
        append("ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n")
        append("\r\n")
    }

    fun parseSsdpLocation(response: String): String? =
        response.lineSequence()
            .firstOrNull { it.startsWith("LOCATION:", ignoreCase = true) }
            ?.substringAfter(':')?.trim()
            ?.takeIf { isPrivateLanUrl(it) }

    /** DLNA devices are on the LAN: reject public/off-LAN URLs so a
     *  spoofed advertiser cannot harvest the credential stream URL. */
    fun isPrivateLanUrl(url: String): Boolean {
        val host = runCatching { URL(url).host }.getOrNull() ?: return false
        if (host == "localhost" || host.endsWith(".local")) return true
        val parts = host.split('.').map { it.toIntOrNull() ?: return false }
        if (parts.size != 4) return false
        return parts[0] == 10 || parts[0] == 127 ||
            (parts[0] == 172 && parts[1] in 16..31) ||
            (parts[0] == 192 && parts[1] == 168) ||
            (parts[0] == 169 && parts[1] == 254)
    }

    /**
     * True when [url] embeds account credentials: userinfo, a
     * sensitive query key, or an Xtream-style credential path
     * (/live|movie|series|timeshift/<user>/<pass>/...). Such
     * a URL must NEVER be handed to the TV as the DLNA direct
     * fallback — the phone relay exists precisely so the TV
     * only ever sees a LAN token URL. If the relay cannot
     * start, the cast fails honestly instead of leaking the
     * account login into TV history/logs. Pure, unit-tested.
     */
    fun urlCarriesCredentials(url: String): Boolean {
        val parsed = runCatching { URL(url) }.getOrNull()
            ?: return true
        if (!parsed.userInfo.isNullOrBlank()) return true
        val query = parsed.query.orEmpty().lowercase()
        val sensitiveKeys = listOf(
            "password=", "passwd=", "token=", "auth=",
            "apikey=", "api_key=", "secret=", "username=",
            "user=", "pass=",
        )
        if (sensitiveKeys.any { it in query }) return true
        val segments = parsed.path.orEmpty()
            .split('/').filter { it.isNotBlank() }
        val credentialRoots = setOf(
            "live", "movie", "series", "timeshift",
        )
        for (i in segments.indices) {
            if (segments[i].lowercase() in credentialRoots &&
                segments.size - i >= 4
            ) {
                return true
            }
        }
        return false
    }

    private fun sameHost(a: String, b: String): Boolean =
        runCatching { URL(a).host.equals(URL(b).host, ignoreCase = true) }
            .getOrDefault(false)

    private fun xmlTag(xml: String, tag: String): String {
        val regex = Regex(
            "<(?:[^:>]+:)?$tag[^>]*>(.*?)</(?:[^:>]+:)?$tag>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        return regex.find(xml)?.groupValues?.getOrNull(1)
            ?.trim().orEmpty()
            .replace("&amp;", "&").replace("&lt;", "<")
            .replace("&gt;", ">").replace("&quot;", "\"")
    }

    private fun resolveUrl(base: String, relative: String): String {
        if (relative.startsWith("http")) return relative
        return runCatching { URL(URL(base), relative).toString() }
            .getOrDefault(relative)
    }

    /** Parse a UPnP device description into a castable device, or null. */
    fun parseDeviceDescription(location: String, xml: String): Device? {
        val name = xmlTag(xml, "friendlyName").ifBlank { "DLNA TV" }
        val manufacturer = xmlTag(xml, "manufacturer")
        val udn = xmlTag(xml, "UDN")
        // Each <service> block: serviceType + controlURL.
        val serviceBlocks = Regex(
            "<(?:[^:>]+:)?service>(.*?)</(?:[^:>]+:)?service>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        ).findAll(xml).map { it.groupValues[1] }.toList()
        // Audit2 #25: honour URLBase (same private host only);
        // service blocks already cover embedded devices.
        val urlBase = xmlTag(xml, "URLBase")
        val base = if (urlBase.isNotBlank() &&
            isPrivateLanUrl(urlBase) && sameHost(location, urlBase)
        ) {
            urlBase
        } else {
            location
        }
        var avTransport = ""
        var rendering = ""
        var connectionManager = ""
        for (block in serviceBlocks) {
            val type = xmlTag(block, "serviceType")
            val control = xmlTag(block, "controlURL")
            if (control.isBlank()) continue
            when {
                type.contains("AVTransport", ignoreCase = true) ->
                    avTransport = resolveUrl(base, control)
                type.contains("RenderingControl", ignoreCase = true) ->
                    rendering = resolveUrl(base, control)
                type.contains("ConnectionManager", ignoreCase = true) ->
                    connectionManager = resolveUrl(base, control)
            }
        }
        if (avTransport.isBlank()) return null
        // Control URLs must stay on the advertiser's LAN host.
        if (!isPrivateLanUrl(avTransport) || !sameHost(location, avTransport)) {
            return null
        }
        if (rendering.isNotBlank() &&
            (!isPrivateLanUrl(rendering) || !sameHost(location, rendering))
        ) {
            rendering = ""
        }
        if (connectionManager.isNotBlank() &&
            (!isPrivateLanUrl(connectionManager) ||
                !sameHost(location, connectionManager))
        ) {
            connectionManager = ""
        }
        return Device(
            name, location, avTransport, rendering, manufacturer,
            connectionManager, udn,
        )
    }

    /**
     * DLNA live target: Samsung renderers reject HLS
     * (application/x-mpegURL) at SetAVTransportURI with HTTP
     * 500 before fetching anything (Mohammed's live channel,
     * 2026-12-24), while the same Xtream live stream serves
     * MPEG-TS by extension. DLNA live therefore always uses
     * the .ts form; phone/Chromecast playback keep HLS.
     * Non-Xtream HLS (generic M3U) cannot flip and stays HLS.
     */
    fun liveTarget(url: String, ext: String, isLive: Boolean): Pair<String, String> {
        if (!isLive) return url to ext
        val flipped = PlaybackRecovery.withLiveFormat(
            url, StreamFormat.TS,
        )
        return if (flipped != url) flipped to "ts" else url to ext
    }

    fun escapeXml(value: String): String = value
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&apos;")

    /**
     * MIME the TV is told to expect. Samsung renderers advertise
     * MKV as video/x-mkv (MiniDLNA/ReadyMedia has a Samsung quirk
     * for exactly this) — the app used to send the standard
     * video/x-matroska, which Samsung's renderer does not match
     * against its sink list, so it errored on connect (v1.2.94).
     */
    fun mimeFor(url: String, ext: String): String {
        val clean = url.substringBefore('?').substringBefore('#')
        return when {
            clean.contains(".m3u8", true) ||
                ext.equals("m3u8", true) -> "application/x-mpegURL"
            clean.endsWith(".mkv", true) ||
                ext.equals("mkv", true) -> "video/x-mkv"
            clean.endsWith(".ts", true) ||
                ext.equals("ts", true) -> "video/mp2t"
            clean.endsWith(".webm", true) ||
                ext.equals("webm", true) -> "video/webm"
            clean.endsWith(".avi", true) ||
                ext.equals("avi", true) -> "video/x-msvideo"
            else -> "video/mp4"
        }
    }

    /**
     * Full DLNA protocolInfo with the flags Samsung checks:
     * OP=11 (time seek AND byte seek) for VOD, OP=01 live;
     * CI=0 (not transcoded); FLAGS streaming + background
     * transfer. OP=01 (byte only, v1.2.94-96) told the TV time
     * seeking was unavailable, and Mohammed's Samsung answered
     * REL_TIME Seek with HTTP 500 — the ±10s buttons never
     * controlled the TV. A bare "http-get:*:mime:*" left
     * Samsung guessing and it rejected MKV outright.
     */
    fun protocolInfoFor(
        url: String, ext: String, isLive: Boolean = false,
    ): String {
        val mime = mimeFor(url, ext)
        // Live TS carries its DLNA profile name and OP=01:
        // the relay advertises a finite length and answers
        // byte ranges (file illusion, see LIVE_DLNA_LENGTH),
        // so claiming byte-seek is honest and matches what
        // Samsung's own sink list advertises for TS.
        val pn = if (isLive && mime == "video/mp2t") {
            "DLNA.ORG_PN=MPEG_TS_HD_NA_ISO;"
        } else ""
        val op = if (isLive) "01" else "11"
        return "http-get:*:$mime:" + pn +
            "DLNA.ORG_OP=$op;DLNA.ORG_CI=0;" +
            "DLNA.ORG_FLAGS=01700000000000000000000000000000"
    }

    fun didlMetadata(
        url: String, ext: String, title: String, posterUrl: String,
        isLive: Boolean = false, durationMs: Long = 0L,
        protocolInfo: String = protocolInfoFor(url, ext, isLive),
        sizeBytes: Long = 0L,
        subtitleUrl: String = "",
    ): String {
        // Poster art gets the same credential guard as the
        // stream (audit #21): provider icon URLs can embed
        // the account login (/movie/USER/PASS/poster.jpg or
        // ?username=&password=), and DIDL metadata lands in
        // TV history/logs. Unsafe art is omitted, never sent.
        val safePoster = CastCredentialGuard.safeAuxUrl(posterUrl)
        val poster = if (safePoster.startsWith("http")) {
            "<upnp:albumArtURI dlna:profileID=\"JPEG_TN\">" +
                escapeXml(safePoster) + "</upnp:albumArtURI>"
        } else ""
        // Live advertises the finite file illusion (length +
        // plausible duration); a live res with neither reads
        // as an empty/endless stream Samsung refuses.
        val duration = when {
            isLive ->
                " duration=\"${formatSeekTime(LIVE_DLNA_DURATION_MS)}.000\""
            durationMs > 0L ->
                " duration=\"${formatSeekTime(durationMs)}.000\""
            else -> ""
        }
        // duration + size + bitrate together are what renderers
        // need to enable seeking (JRiver/Samsung seek reports);
        // duration alone left Samsung's seek disabled.
        val size = when {
            isLive -> " size=\"$LIVE_DLNA_LENGTH\""
            sizeBytes > 0L -> " size=\"$sizeBytes\""
            else -> ""
        }
        val bitrate = if (!isLive && sizeBytes > 0L && durationMs > 0L) {
            " bitrate=\"${sizeBytes * 8 / (durationMs / 1000).coerceAtLeast(1)}\""
        } else ""
        // Samsung external-subtitle extension (Batch B, opt-in):
        // CaptionInfoEx points the TV at the relay-served Arabic
        // SRT sidecar; CaptionInfo + a text/srt res cover the
        // other Samsung generations. Empty subtitleUrl = DIDL
        // byte-identical to before.
        val caption = if (subtitleUrl.isNotBlank()) {
            "<sec:CaptionInfoEx sec:type=\"srt\">" +
                escapeXml(subtitleUrl) + "</sec:CaptionInfoEx>" +
                "<sec:CaptionInfo>" + escapeXml(subtitleUrl) +
                "</sec:CaptionInfo>" +
                "<res protocolInfo=\"http-get:*:text/srt:*\">" +
                escapeXml(subtitleUrl) + "</res>"
        } else {
            ""
        }
        val secNs = if (subtitleUrl.isNotBlank()) {
            " xmlns:sec=\"http://www.sec.co.kr/\""
        } else {
            ""
        }
        return "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" " +
            "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
            "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\" " +
            "xmlns:dlna=\"urn:schemas-dlna-org:metadata-1-0/\"" + secNs + ">" +
            "<item id=\"0\" parentID=\"-1\" restricted=\"1\">" +
            "<dc:title>${escapeXml(title)}</dc:title>" +
            "<upnp:class>object.item.videoItem" +
            (if (isLive) "" else ".movie") + "</upnp:class>" +
            poster +
            "<res protocolInfo=\"${escapeXml(protocolInfo)}\"$duration$size$bitrate>" +
            escapeXml(url) + "</res>" + caption + "</item></DIDL-Lite>"
    }

    /** Sink protocolInfo entries a TV advertises (GetProtocolInfo). */
    fun parseSinkProtocolInfo(xml: String): List<String> =
        xmlTag(xml, "Sink").split(',')
            .map { it.trim() }.filter { it.isNotBlank() }

    /**
     * Pick the TV's own advertised protocolInfo for our MIME so
     * the metadata matches its sink list byte-for-byte. Falls
     * back to our constructed value when the TV advertises
     * nothing usable (or has no ConnectionManager).
     */
    fun chooseProtocolInfo(
        sink: List<String>, url: String, ext: String,
        isLive: Boolean = false,
    ): String {
        val mime = mimeFor(url, ext)
        val aliases = when (mime) {
            "video/x-mkv" -> listOf("video/x-mkv", "video/x-matroska")
            "video/mp2t" -> listOf(
                "video/mp2t", "video/vnd.dlna.mpeg-tts", "video/mpeg",
            )
            "application/x-mpegURL" -> listOf(
                "application/x-mpegURL",
                "application/vnd.apple.mpegurl",
                "audio/x-mpegurl", "video/mp2t",
            )
            else -> listOf(mime)
        }
        for (alias in aliases) {
            sink.firstOrNull {
                it.contains(":$alias:", ignoreCase = true)
            }?.let { advertised ->
                if (isLive) return advertised
                // Mirror the TV's own string, but upgrade OP to
                // 11 (time+byte seek): Samsung advertises OP=01
                // and then rejects REL_TIME Seek outright, which
                // is why ±10s never moved Mohammed's TV. Our
                // relay really does support both (range serving
                // + clip restart), so claiming both is honest.
                return if (advertised.contains("DLNA.ORG_OP=")) {
                    advertised.replace(
                        Regex("DLNA\\.ORG_OP=[0-9a-fA-F]{2}"),
                        "DLNA.ORG_OP=11",
                    )
                } else {
                    "$advertised;DLNA.ORG_OP=11"
                }
            }
        }
        return protocolInfoFor(url, ext, isLive)
    }

    /** CurrentTransportState from GetTransportInfo. */
    fun parseTransportState(xml: String): String =
        xmlTag(xml, "CurrentTransportState").uppercase()

    fun parseTransportStatus(xml: String): String =
        xmlTag(xml, "CurrentTransportStatus").uppercase()

    /**
     * UPnP SOAP fault detail ("714 Illegal MIME-type" etc.)
     * for diagnostics: the bare HTTP 500 hid WHY Samsung
     * rejected live, so every fix was guesswork.
     */
    fun parseSoapFault(xml: String): String {
        val code = xmlTag(xml, "errorCode")
        val description = xmlTag(xml, "errorDescription")
            .ifBlank { xmlTag(xml, "faultstring") }
        return listOf(code, description)
            .filter { it.isNotBlank() }.joinToString(" ")
    }

    fun soapEnvelope(serviceType: String, action: String, args: String): String =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
            "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">" +
            "<s:Body><u:$action xmlns:u=\"$serviceType\">$args</u:$action>" +
            "</s:Body></s:Envelope>"

    fun formatSeekTime(positionMs: Long): String {
        val totalSec = (positionMs / 1000L).coerceAtLeast(0L)
        return "%d:%02d:%02d".format(
            totalSec / 3600, (totalSec / 60) % 60, totalSec % 60,
        )
    }

    /**
     * UPnP time "H:MM:SS[.fraction]" to ms. Audit v1.2.83: many TVs
     * answer RelTime as "0:12:34.000" — the old whole-second parse
     * dropped the fractional field, got 2 parts and returned 0, so
     * DLNA progress/seek-back silently read position zero.
     * "NOT_IMPLEMENTED" and other non-times also read as 0.
     */
    fun parseUpnpTimeMs(value: String): Long {
        val parts = value.trim().split(':')
        if (parts.size != 3) return 0L
        val hours = parts[0].toLongOrNull() ?: return 0L
        val minutes = parts[1].toLongOrNull() ?: return 0L
        val seconds = parts[2].toDoubleOrNull() ?: return 0L
        if (hours < 0 || minutes < 0 || seconds < 0.0) return 0L
        return ((hours * 3600 + minutes * 60) * 1000.0 +
            seconds * 1000.0).toLong()
    }

    fun parsePositionMs(xml: String): Long =
        parseUpnpTimeMs(xmlTag(xml, "RelTime"))

    fun parseDurationMs(xml: String): Long =
        parseUpnpTimeMs(xmlTag(xml, "TrackDuration"))

    fun parseVolume(xml: String): Int =
        xmlTag(xml, "CurrentVolume").toIntOrNull()?.coerceIn(0, 100) ?: -1

    fun formatWarning(
        url: String, ext: String, isLive: Boolean = false,
    ): String? = when {
        url.startsWith("file:") || url.startsWith("content:") ->
            "Downloaded files can't be sent by DLNA — the TV can't reach phone storage."
        isLive && liveTarget(url, ext, true).second == "ts" ->
            "Live channels are sent to Samsung as TS for DLNA."
        url.contains(".m3u8", true) ->
            "Many Samsung TVs play HLS over DLNA, but some reject it. " +
                "MP4 copies are the most reliable."
        else -> null
    }

    /** SSDP discovery on the local Wi-Fi (same network as the TV). */
    suspend fun discover(context: Context, timeoutMs: Int = 3500): List<Device> =
        withContext(Dispatchers.IO) {
            val wifi = context.applicationContext
                .getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val lock = wifi?.createMulticastLock("streamora-dlna")
            lock?.setReferenceCounted(false)
            runCatching { lock?.acquire() }
            try {
                val locations = LinkedHashSet<String>()
                MulticastSocket().use { socket ->
                    socket.soTimeout = 700
                    val group = InetAddress.getByName("239.255.255.250")
                    val payload = ssdpSearchRequest()
                        .toByteArray(Charsets.UTF_8)
                    repeat(2) {
                        socket.send(
                            DatagramPacket(payload, payload.size, group, 1900)
                        )
                    }
                    val deadline = System.currentTimeMillis() + timeoutMs
                    val buffer = ByteArray(8192)
                    while (System.currentTimeMillis() < deadline) {
                        // Leaving the player cancels discovery instead
                        // of holding the multicast lock to timeout.
                        currentCoroutineContext().ensureActive()
                        val packet = DatagramPacket(buffer, buffer.size)
                        runCatching { socket.receive(packet) }
                            .onSuccess {
                                val text = String(
                                    packet.data, 0, packet.length,
                                    Charsets.UTF_8,
                                )
                                // Audit2 #25: responder must be
                                // private LAN and LOCATION host
                                // must be the responder itself.
                                val sourceHost =
                                    packet.address?.hostAddress.orEmpty()
                                if (locations.size < 32 &&
                                    isPrivateLanUrl(
                                        "http://$sourceHost/",
                                    )
                                ) {
                                    parseSsdpLocation(text)
                                        ?.takeIf {
                                            runCatching {
                                                URL(it).host.equals(
                                                    sourceHost, true,
                                                )
                                            }.getOrDefault(false)
                                        }?.let(locations::add)
                                }
                            }
                    }
                }
                // Parallel, per-location timeout (audit2 #25).
                coroutineScope {
                    locations.map { location ->
                        async {
                            withTimeoutOrNull(4_000L) {
                                fetchDescription(location)
                            }
                        }
                    }.awaitAll().filterNotNull()
                }.distinctBy { it.avTransportUrl }
            } finally {
                runCatching { if (lock?.isHeld == true) lock.release() }
            }
        }

    private val PlaybackNetClient
        get() = com.neo.novastream.data.PlaybackNet.client

    private suspend fun fetchDescription(location: String): Device? =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder().url(location).build()
                val xml = PlaybackNetClient.newCall(request)
                    .execute().use {
                        com.neo.novastream.data.BoundedBody.readString(
                            it.body,
                            com.neo.novastream.data.BoundedBody
                                .SMALL_BYTES,
                        ).orEmpty()
                    }
                parseDeviceDescription(location, xml)
            }.getOrNull()
        }

    /**
     * Direct unicast probe of one TV address -- no multicast,
     * so it works when phone and TV sit on different Wi-Fi
     * bands/subnets and SSDP search cannot cross. First a
     * unicast SSDP M-SEARCH to the TV itself, then the known
     * Samsung/DLNA description URLs.
     */
    suspend fun probeAddress(host: String): Device? {
        val locations = LinkedHashSet<String>()
        withContext(Dispatchers.IO) {
            runCatching {
                MulticastSocket().use { socket ->
                    socket.soTimeout = PROBE_TIMEOUT_MS
                    val target = InetAddress.getByName(host)
                    val payload = ssdpSearchRequest()
                        .toByteArray(Charsets.UTF_8)
                    repeat(2) {
                        socket.send(
                            DatagramPacket(
                                payload, payload.size, target, 1900,
                            ),
                        )
                    }
                    val buffer = ByteArray(8192)
                    repeat(4) {
                        val packet = DatagramPacket(
                            buffer, buffer.size,
                        )
                        runCatching { socket.receive(packet) }
                            .onSuccess {
                                val text = String(
                                    packet.data, 0, packet.length,
                                    Charsets.UTF_8,
                                )
                                val sourceHost =
                                    packet.address?.hostAddress.orEmpty()
                                if (locations.size < 8) {
                                    parseSsdpLocation(text)
                                        ?.takeIf {
                                            runCatching {
                                                URL(it).host.equals(
                                                    sourceHost, true,
                                                )
                                            }.getOrDefault(false)
                                        }?.let(locations::add)
                                }
                            }
                    }
                }
            }
        }
        for (location in locations) {
            fetchDescription(location)?.let { return it }
        }
        for (candidate in RememberedTv.manualCandidateUrls(host)) {
            fetchDescription(candidate)?.let { return it }
        }
        return null
    }

    /**
     * Plain 3-step reachability check for one TV: description
     * answers (found), AVTransport answers (commands), and the
     * TV fetches a tiny token probe from the phone (fetch --
     * the step router band separation / AP isolation breaks).
     * The probe carries no stream and no credentials, and the
     * TV is stopped afterwards.
     */
    suspend fun checkReachability(
        device: Device,
    ): RememberedTv.CheckResult {
        val found = fetchDescription(device.location) != null ||
            probeAddress(RememberedTv.hostOf(device.avTransportUrl)) !=
            null
        if (!found) return RememberedTv.checkResult(false, false, false)
        val state = runCatching { transportState(device) }
            .getOrNull()
        if (state == null) {
            return RememberedTv.checkResult(true, false, false)
        }
        // Audit2 #25: never hijack a TV already playing.
        if (state == "PLAYING" || state == "TRANSITIONING") {
            return RememberedTv.checkResult(true, true, false)
        }
        val tvHost = RememberedTv.hostOf(device.avTransportUrl)
        val phoneIp = DlnaRelay.lanAddressFor(tvHost)
            ?: return RememberedTv.checkResult(true, true, false)
        val probe = FetchProbe(phoneIp)
        val fetched = try {
            val probeUrl = probe.start()
            runCatching {
                soap(
                    device.avTransportUrl, AV_TRANSPORT,
                    "SetAVTransportURI",
                    "<InstanceID>0</InstanceID>" +
                        "<CurrentURI>${escapeXml(probeUrl)}" +
                        "</CurrentURI>" +
                        "<CurrentURIMetaData></CurrentURIMetaData>",
                )
                soap(
                    device.avTransportUrl, AV_TRANSPORT, "Play",
                    "<InstanceID>0</InstanceID><Speed>1</Speed>",
                )
            }
            withContext(Dispatchers.IO) { probe.awaitFetch() }
        } finally {
            runCatching { stop(device) }
            probe.close()
        }
        return RememberedTv.checkResult(true, true, fetched)
    }

    private suspend fun soap(
        controlUrl: String,
        serviceType: String,
        action: String,
        args: String,
    ): String = withContext(Dispatchers.IO) {
        val body = soapEnvelope(serviceType, action, args)
            .toRequestBody("text/xml; charset=utf-8".toMediaType())
        val request = Request.Builder()
            .url(controlUrl)
            .post(body)
            .header("SOAPACTION", "\"$serviceType#$action\"")
            .build()
        val call = PlaybackNetClient.newCall(request)
        // Cancelling the caller (leaving the player) aborts the
        // in-flight SOAP call instead of blocking on the TV.
        val cancelHandle = currentCoroutineContext()[Job]
            ?.invokeOnCompletion { cause -> if (cause != null) runCatching { call.cancel() } }
        try {
            call.execute().use { response ->
                val text = com.neo.novastream.data.BoundedBody.readString(response.body, com.neo.novastream.data.BoundedBody.SMALL_BYTES).orEmpty()
                if (!response.isSuccessful || text.contains("Fault", ignoreCase = true) &&
                    text.contains("faultstring", ignoreCase = true)
                ) {
                    val fault = parseSoapFault(text)
                    throw IllegalStateException(
                        "TV rejected $action (HTTP ${response.code}" +
                            (if (fault.isNotBlank()) ", $fault" else "") +
                            "). Format may be unsupported by this TV."
                    )
                }
                text
            }
        } catch (e: java.io.IOException) {
            currentCoroutineContext().ensureActive()
            throw e
        } finally {
            cancelHandle?.dispose()
        }
    }

    private const val AV_TRANSPORT =
        "urn:schemas-upnp-org:service:AVTransport:1"
    private const val RENDERING =
        "urn:schemas-upnp-org:service:RenderingControl:1"
    private const val CONNECTION_MANAGER =
        "urn:schemas-upnp-org:service:ConnectionManager:1"

    /**
     * Start playback on the TV. Returns true when no resume seek
     * was needed or the TV accepted it; false when the TV ignored
     * the resume position (playback still started, from 0) so the
     * UI can say so instead of claiming a clean resume. TVs often
     * reject a Seek sent before they finish buffering the new URI,
     * so a failed first seek is retried once after a short wait.
     */
    suspend fun playOn(
        device: Device,
        url: String,
        relayUrl: String = "",
        ext: String,
        title: String,
        posterUrl: String,
        startMs: Long,
        isLive: Boolean,
        durationMs: Long = 0L,
        subtitleUrl: String = "",
    ): Boolean {
        // Ask the TV what it actually accepts and mirror its own
        // protocolInfo string in the metadata (Samsung is strict).
        val sink = if (device.connectionManagerUrl.isNotBlank()) {
            runCatching {
                parseSinkProtocolInfo(
                    soap(
                        device.connectionManagerUrl, CONNECTION_MANAGER,
                        "GetProtocolInfo", "",
                    )
                )
            }.getOrDefault(emptyList())
        } else emptyList()
        val advertised = chooseProtocolInfo(sink, url, ext, isLive)
        DlnaRelay.noteEvent(
            "TV sink entries: ${sink.size}; using " +
                advertised.substringAfter("*:").take(SINK_LOG_CHARS),
        )
        // Attempts, most-correct first. Samsung units differ:
        // some want their advertised string, some reject DIDL
        // entirely and only play with empty metadata, some only
        // accept the standard matroska MIME. A failed attempt is
        // detected by polling transport state — SetAVTransportURI
        // itself "succeeds" even when the TV then errors fetching.
        // Relay first (v1.2.95): the TV fetching the Xtream URL
        // itself kept erroring on Mohammed's Samsung even with
        // correct metadata — servers reject the TV's user-agent /
        // redirects / ignored Range. The phone relay fetches like
        // playback and serves proper DLNA ranges. Direct URL is
        // the last resort (e.g. router AP-isolation blocks the
        // TV reaching the phone).
        // Relay ONLY, fail closed: the direct stream URL can
        // carry account credentials in arbitrary M3U path/query
        // forms no detector can prove safe, so it never reaches
        // the TV. Relay unavailable = honest cast failure.
        val fetchUrls = listOf(relayUrl)
            .filter { it.isNotBlank() }.distinct()
        if (fetchUrls.isEmpty()) {
            throw IllegalStateException(
                "TV relay unavailable, so the stream was not " +
                    "sent directly to the TV. Check phone and " +
                    "TV are on the same Wi-Fi and try again."
            )
        }
        // With an Arabic sidecar (opt-in) the relay attempt
        // carries CaptionInfoEx first; if this TV generation
        // rejects caption metadata, the same relay URL is retried
        // without it, then with empty metadata — subtitles must
        // never cost the cast itself. The sidecar only exists on
        // the relay, so the direct-URL attempt never carries it.
        // Live protocolInfo dialects: Samsung generations
        // disagree on the TS/HLS MIME they accept in DIDL and
        // answer SetAVTransportURI HTTP 500 for the wrong one,
        // so live tries the TV-advertised string, our mp2t,
        // the DLNA mpeg-tts profile, then empty metadata.
        val protocolVariants =
            liveProtocolVariants(advertised, relayUrl, ext, isLive)
                .let { variants ->
                    orderLiveVariants(
                        variants,
                        learnedLiveProtocol[device.avTransportUrl],
                    )
                }
        warmIfLive(isLive)
        val attempts = buildCastAttempts(
            fetchUrls, relayUrl, subtitleUrl, protocolVariants,
            ext, title, posterUrl, isLive, durationMs,
        )
        var lastError: Exception? = null
        // Live gets an automatic second pass (best dialect +
        // empty metadata, re-warmed): the manual "try again"
        // that worked for Mohammed now happens inside the
        // first tap, before any error reaches him.
        val passes = if (isLive) 2 else 1
        for (pass in 0 until passes) {
            val passAttempts = castPassAttempts(attempts, pass)
            for ((attemptIndex, attempt) in
                passAttempts.withIndex()) {
                val result = runCastAttempt(
                    device, attempt, attemptIndex, pass,
                    attempts.size, isLive, startMs, durationMs,
                    ext, title, posterUrl,
                )
                if (result.isSuccess) {
                    return result.getOrThrow()
                }
                lastError = result.exceptionOrNull() as? Exception
            }
        }
        throw IllegalStateException(
            rejectionMessage(isLive, lastError),
        )
    }

    /**
     * Wait (bounded) until the TV transport is terminal, so a
     * fallback attempt never overlaps the previous fetch.
     * Unreachable/unknown states time out and the caller
     * proceeds — a dead TV must not hang the cast forever.
     */

    private suspend fun runCastAttempt(
        device: Device,
        attempt: Triple<String, String, String>,
        attemptIndex: Int,
        pass: Int,
        attemptCount: Int,
        isLive: Boolean,
        startMs: Long,
        durationMs: Long,
        ext: String,
        title: String,
        posterUrl: String,
    ): Result<Boolean> {
        val (fetchUrl, metadata, protocol) = attempt
        DlnaRelay.noteEvent(
            "Cast attempt ${attemptIndex + 1}/$attemptCount" +
                if (metadata.isBlank()) " (empty metadata)" else "",
        )
        return try {
            // Clear previous (errored) transport; between
            // attempts wait for TV stop so fetches never overlap
            // (max-1 connection rule).
            runCatching { stop(device) }
            if (attemptIndex > 0 || pass > 0) {
                awaitTerminal(device)
            } else {
                delay(CAST_SETTLE_MS)
            }
            soap(
                device.avTransportUrl, AV_TRANSPORT,
                "SetAVTransportURI",
                "<InstanceID>0</InstanceID>" +
                    "<CurrentURI>${escapeXml(fetchUrl)}</CurrentURI>" +
                    "<CurrentURIMetaData>${escapeXml(metadata)}" +
                    "</CurrentURIMetaData>",
            )
            delay(CAST_POLL_MS)
            soap(
                device.avTransportUrl, AV_TRANSPORT, "Play",
                "<InstanceID>0</InstanceID><Speed>1</Speed>",
            )
            if (!awaitPlaying(
                    device, isLive,
                    requireFlow = DlnaRelay.isRunning &&
                        fetchUrl.contains("/s/"),
                )) {
                Result.failure(
                    IllegalStateException(
                        "TV couldn't play this format over DLNA.",
                    ),
                )
            } else {
                if (isLive && protocol.isNotBlank()) {
                    learnedLiveProtocol[
                        device.avTransportUrl
                    ] = protocol
                }
                Result.success(
                    resumeOnTv(
                        device, isLive, startMs, durationMs,
                        ext, title, posterUrl,
                    ),
                )
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            Result.failure(e)
        }
    }

    /**
     * Exact resume decision (audit #24): any positive VOD
     * start position gets a real seek — the old <=5s skip
     * silently restarted a 4s resume from 0 while reporting
     * success. Live has no resume position. Pure, tested.
     */
    fun needsResumeSeek(isLive: Boolean, startMs: Long): Boolean =
        !isLive && startMs > 0L

    /** Exact resume: seek, retry once after buffering. */
    private suspend fun resumeOnTv(
        device: Device,
        isLive: Boolean,
        startMs: Long,
        durationMs: Long,
        ext: String,
        title: String,
        posterUrl: String,
    ): Boolean {
        var resumed = !needsResumeSeek(isLive, startMs)
        if (!resumed) {
            resumed = runCatching {
                seekWithFallback(
                    device, startMs, durationMs, ext,
                    title, posterUrl, fromMs = 0L,
                )
            }.isSuccess
        }
        if (!resumed) {
            delay(1_500L)
            resumed = runCatching {
                seekWithFallback(
                    device, startMs, durationMs, ext,
                    title, posterUrl, fromMs = 0L,
                )
            }.isSuccess
        }
        return resumed
    }

    /** Pre-warm live upstream before telling TV to play. */
    private suspend fun warmIfLive(isLive: Boolean) {
        if (isLive) {
            withContext(Dispatchers.IO) {
                runCatching { DlnaRelay.warmLive() }
            }
        }
    }

    private fun buildCastAttempts(
        fetchUrls: List<String>,
        relayUrl: String,
        subtitleUrl: String,
        protocolVariants: List<String>,
        ext: String,
        title: String,
        posterUrl: String,
        isLive: Boolean,
        durationMs: Long,
    ): List<Triple<String, String, String>> =
        fetchUrls.flatMap { fetchUrl ->
            val caption =
                if (fetchUrl == relayUrl) subtitleUrl else ""
            protocolVariants.mapIndexed { index, protocol ->
                Triple(
                    fetchUrl,
                    didlMetadata(
                        fetchUrl, ext, title, posterUrl, isLive,
                        durationMs, protocol,
                        sizeBytes = DlnaRelay.probedTotalBytes,
                        subtitleUrl =
                            if (index == 0) caption else "",
                    ),
                    protocol,
                )
            } + Triple(fetchUrl, "", "")
        }.distinct()

    /** Pass 0 = all dialects; live pass 1 = best + empty. */
    private suspend fun castPassAttempts(
        attempts: List<Triple<String, String, String>>,
        pass: Int,
    ): List<Triple<String, String, String>> =
        if (pass == 0) {
            attempts
        } else {
            DlnaRelay.noteEvent("Live auto-retry: second pass")
            delay(LIVE_RETRY_DELAY_MS)
            warmIfLive(isLive = true)
            attempts.take(1) + attempts.takeLast(1)
        }

    private fun rejectionMessage(
        isLive: Boolean, lastError: Exception?,
    ): String = if (isLive) {
        "TV rejected this live channel over DLNA. " +
            "Check the relay diagnostics below, then " +
            "try another copy of the channel. (" +
            (lastError?.message ?: "unknown") + ")"
    } else {
        "TV rejected this title over DLNA. Check the relay " +
            "diagnostics below — if the TV fetched megabytes " +
            "then stopped, this copy's codec/container " +
            "doesn't suit the TV; try an MP4/FHD copy. (" +
            (lastError?.message ?: "unknown") + ")"
    }

    /** Learned dialect first, rest unchanged. */
    fun orderLiveVariants(
        variants: List<String>, learned: String?,
    ): List<String> = if (learned != null && learned in variants) {
        listOf(learned) + variants.filter { it != learned }
    } else {
        variants
    }

    private fun liveProtocolVariants(
        advertised: String, relayUrl: String, ext: String,
        isLive: Boolean,
    ): List<String> = if (isLive) {
        listOf(
            advertised,
            protocolInfoFor(relayUrl, ext, isLive = true),
            "http-get:*:video/vnd.dlna.mpeg-tts:" +
                "DLNA.ORG_OP=01;DLNA.ORG_CI=0;" +
                "DLNA.ORG_FLAGS=01700000000000000000000000000000",
            "http-get:*:video/mpeg:" +
                "DLNA.ORG_PN=MPEG_TS_HD_NA_ISO;DLNA.ORG_OP=01;" +
                "DLNA.ORG_CI=0;" +
                "DLNA.ORG_FLAGS=01700000000000000000000000000000",
            "http-get:*:application/vnd.apple.mpegurl:" +
                "DLNA.ORG_OP=01;DLNA.ORG_CI=0;" +
                "DLNA.ORG_FLAGS=01700000000000000000000000000000",
        ).distinct()
    } else listOf(advertised)

    private suspend fun awaitTerminal(device: Device) {
        repeat(10) {
            val state = runCatching { transportState(device) }
                .getOrNull()
            if (state == null ||
                DlnaRelay.isTerminalTransport(state)
            ) {
                return
            }
            delay(400L)
        }
    }

    /**
     * True once the TV reports PLAYING (or is clearly buffering
     * toward it); false when it errors/stops. Without this the
     * app claimed success while the TV showed its error dialog.
     */
    private suspend fun awaitPlaying(
        device: Device,
        isLive: Boolean = false,
        requireFlow: Boolean = false,
    ): Boolean {
        val flowBaseline = DlnaRelay.bytesServedTotal()
        var sawTransition = false
        var lastState = ""
        repeat(CAST_POLL_TRIES) {
            delay(CAST_POLL_MS)
            val xml = runCatching {
                soap(
                    device.avTransportUrl, AV_TRANSPORT,
                    "GetTransportInfo", "<InstanceID>0</InstanceID>",
                )
            }.getOrNull() ?: return@repeat
            val state = parseTransportState(xml)
            val status = parseTransportStatus(xml)
            if (state != lastState) {
                lastState = state
                DlnaRelay.noteEvent("TV transport: $state $status")
            }
            // Live PLAYING with zero relayed bytes is the TV
            // showing its error over a dead fetch, not success.
            // Audit2 #25: relay byte-flow proof for VOD too.
            val flowing = !(isLive || requireFlow) ||
                DlnaRelay.bytesServedTotal() >
                flowBaseline + LIVE_FLOW_BYTES
            when {
                state == "PLAYING" && flowing -> return true
                status.contains("ERROR") -> return false
                state == "TRANSITIONING" -> sawTransition = true
                state == "STOPPED" && sawTransition -> return false
                state == "PAUSED_PLAYBACK" && flowing -> return true
            }
        }
        // Still transitioning after ~7s: slow server, give it the
        // benefit of the doubt rather than restarting playback.
        // Live only when bytes really flowed.
        return sawTransition &&
            (!(isLive || requireFlow) ||
                DlnaRelay.bytesServedTotal() >
                flowBaseline + LIVE_FLOW_BYTES)
    }

    suspend fun pause(device: Device) {
        soap(
            device.avTransportUrl, AV_TRANSPORT, "Pause",
            "<InstanceID>0</InstanceID>",
        )
    }

    suspend fun resume(device: Device) {
        soap(
            device.avTransportUrl, AV_TRANSPORT, "Play",
            "<InstanceID>0</InstanceID><Speed>1</Speed>",
        )
    }

    suspend fun stop(device: Device) {
        soap(
            device.avTransportUrl, AV_TRANSPORT, "Stop",
            "<InstanceID>0</InstanceID>",
        )
    }

    suspend fun seek(device: Device, positionMs: Long) {
        soap(
            device.avTransportUrl, AV_TRANSPORT, "Seek",
            "<InstanceID>0</InstanceID><Unit>REL_TIME</Unit>" +
                "<Target>${formatSeekTime(positionMs)}</Target>",
        )
    }

    /** "HH:MM:SS" — some Samsung renderers reject "H:MM:SS". */
    fun formatSeekTimePadded(positionMs: Long): String {
        val totalSec = (positionMs / 1000L).coerceAtLeast(0L)
        return "%02d:%02d:%02d".format(
            totalSec / 3600, (totalSec / 60) % 60, totalSec % 60,
        )
    }

    /**
     * Seek dialect that last worked per TV (by control URL), so
     * repeat seeks go straight to it instead of re-running the
     * failing dialects (each HTTP 500 round-trip is slow and
     * Samsung sometimes wedges after rejected seeks).
     */
    private val learnedSeekUnit = mutableMapOf<String, String>()

    /** Byte offset for [targetMs] in a file of [totalBytes]. */
    fun byteOffsetFor(targetMs: Long, durationMs: Long, totalBytes: Long): Long {
        if (durationMs <= 0L || totalBytes <= 0L) return -1L
        return (totalBytes.toDouble() * targetMs.coerceAtLeast(0L).toDouble() /
            durationMs.toDouble()).toLong().coerceIn(0L, totalBytes - 1)
    }

    /**
     * Did the TV really move? Near the target AND (when the jump
     * was big) actually travelled — a ±10s target is always
     * "near" the old spot, so nearness alone false-positived in
     * v1.2.96 while the TV never moved.
     */
    fun seekMoved(fromMs: Long, targetMs: Long, nowMs: Long, durationMs: Long): Boolean {
        if (nowMs < 0L) return false
        // Audit2 #25: 20s-off is not "moved".
        val tolerance = maxOf(
            5_000L, minOf(durationMs / 200L, 15_000L),
        )
        if (kotlin.math.abs(nowMs - targetMs) > tolerance) return false
        val jump = targetMs - fromMs
        if (kotlin.math.abs(jump) <= 15_000L) {
            // Small jump: require at least half of it travelled
            // in the right direction (position polls are coarse).
            val travelled = nowMs - fromMs
            return if (jump >= 0L) travelled >= jump / 2
            else travelled <= jump / 2
        }
        return true
    }

    /**
     * Seek that actually works on picky TVs (v1.2.97).
     * Mohammed's Samsung 7 Series answered REL_TIME Seek with
     * HTTP 500 and ±10s never controlled the TV: Samsung
     * renderers seek by BYTE (X_DLNA_REL_BYTE), not by time,
     * and our OP=01 metadata told it time seek was off. Order
     * now: learned dialect, byte seek first (Samsung), then
     * REL_TIME dialects, then pause→seek→play. Each accepted
     * seek is verified by real movement; the winning dialect
     * is remembered. Throws only when every dialect failed —
     * the caller then falls back to the relay clip restart.
     */
    suspend fun seekRobust(
        device: Device,
        targetMs: Long,
        durationMs: Long = 0L,
        totalBytes: Long = 0L,
        fromMs: Long = -1L,
    ) {
        val target = targetMs.coerceAtLeast(0L)
        val from = if (fromMs >= 0L) fromMs else
            runCatching { effectivePositionInfo(device).first }
                .getOrDefault(0L)
        var size = totalBytes
        if (size <= 0L) {
            size = runCatching { bytePositionInfo(device).first }
                .getOrDefault(0L)
        }
        if (size <= 0L) size = DlnaRelay.probedTotalBytes
        val clipBase = DlnaRelay.clipStartMs
        // In clip mode the TV's own timeline starts at clipBase;
        // SOAP seeks address the clip, not the whole title.
        val clipTarget = (target - clipBase).coerceAtLeast(0L)
        val clipDuration = (durationMs - clipBase).coerceAtLeast(0L)
        val clipSize = if (size > 0L && clipBase > 0L && durationMs > 0L) {
            size - byteOffsetFor(clipBase, durationMs, size)
        } else size
        val attempts = mutableListOf<Pair<String, String>>()
        fun add(unit: String, value: String) {
            if (attempts.none { it.first == unit && it.second == value }) {
                attempts += unit to value
            }
        }
        val byteOffset = byteOffsetFor(clipTarget, clipDuration, clipSize)
        val learned = learnedSeekUnit[device.avTransportUrl]
        val orderedUnits = listOfNotNull(
            learned, "X_DLNA_REL_BYTE", "REL_TIME", "REL_TIME_PLAIN",
            "ABS_TIME",
        ).distinct()
        for (unit in orderedUnits) {
            when (unit) {
                "X_DLNA_REL_BYTE" ->
                    if (byteOffset >= 0L) add(unit, byteOffset.toString())
                "REL_TIME" -> add(unit, formatSeekTimePadded(clipTarget))
                "REL_TIME_PLAIN" ->
                    add("REL_TIME", formatSeekTime(clipTarget))
                "ABS_TIME" -> add(unit, formatSeekTimePadded(clipTarget))
            }
        }
        var lastError: Exception? = null
        for ((unit, value) in attempts) {
            try {
                soap(
                    device.avTransportUrl, AV_TRANSPORT, "Seek",
                    "<InstanceID>0</InstanceID><Unit>$unit</Unit>" +
                        "<Target>$value</Target>",
                )
                if (awaitSeekMoved(device, from, target, durationMs)) {
                    learnedSeekUnit[device.avTransportUrl] = unit
                    DlnaRelay.noteSeek("TV seek OK via $unit")
                    return
                }
                lastError = IllegalStateException(
                    "TV accepted $unit seek but did not move",
                )
                DlnaRelay.noteSeek("TV accepted $unit but did not move")
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                lastError = e
                DlnaRelay.noteSeek("TV rejected $unit seek")
            }
        }
        // Last SOAP resort: some renderers only seek while paused.
        try {
            runCatching { pause(device) }
            delay(300L)
            soap(
                device.avTransportUrl, AV_TRANSPORT, "Seek",
                "<InstanceID>0</InstanceID><Unit>REL_TIME</Unit>" +
                    "<Target>${formatSeekTimePadded(clipTarget)}</Target>",
            )
            runCatching { resume(device) }
            if (awaitSeekMoved(device, from, target, durationMs)) {
                learnedSeekUnit[device.avTransportUrl] = "REL_TIME"
                return
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            runCatching { resume(device) }
            lastError = e
        }
        throw IllegalStateException(
            "The TV couldn't seek this title. " +
                "It is still playing — try again in a moment.",
            lastError,
        )
    }

    /** Poll until the TV's effective position really moved. */
    private suspend fun awaitSeekMoved(
        device: Device,
        fromMs: Long,
        targetMs: Long,
        durationMs: Long,
    ): Boolean {
        repeat(7) {
            delay(700L)
            val pos = runCatching { effectivePositionInfo(device).first }
                .getOrDefault(-1L)
            if (seekMoved(fromMs, targetMs, pos, durationMs)) return true
        }
        return false
    }

    /**
     * Guaranteed seek when the TV refuses every SOAP dialect:
     * restart playback from a relay "clip" that starts at the
     * target byte offset (header preserved for MKV). The TV
     * just plays a new stream; position tracking adds the clip
     * offset back. Returns false when no clip is possible
     * (live/HLS/unknown size) or the TV rejects the clip, after
     * restoring full-stream playback.
     */
    suspend fun seekViaClipRestart(
        device: Device,
        targetMs: Long,
        durationMs: Long,
        ext: String,
        title: String,
        posterUrl: String,
    ): Boolean {
        val clip = withContext(Dispatchers.IO) {
            DlnaRelay.prepareClip(targetMs, durationMs)
        } ?: return false
        val remainingMs = (durationMs - DlnaRelay.clipStartMs)
            .coerceAtLeast(0L)
        val remainingBytes = DlnaRelay.clipRemainingBytes
        val metadata = didlMetadata(
            clip, ext, title, posterUrl, isLive = false,
            durationMs = remainingMs, sizeBytes = remainingBytes,
            subtitleUrl = DlnaRelay.subtitleUrl(),
        )
        val ok = runCatching {
            runCatching { stop(device) }
            delay(250L)
            soap(
                device.avTransportUrl, AV_TRANSPORT, "SetAVTransportURI",
                "<InstanceID>0</InstanceID>" +
                    "<CurrentURI>${escapeXml(clip)}</CurrentURI>" +
                    "<CurrentURIMetaData>${escapeXml(metadata)}" +
                    "</CurrentURIMetaData>",
            )
            delay(300L)
            soap(
                device.avTransportUrl, AV_TRANSPORT, "Play",
                "<InstanceID>0</InstanceID><Speed>1</Speed>",
            )
            awaitPlaying(device, requireFlow = true)
        }.getOrDefault(false)
        if (ok) {
            DlnaRelay.noteSeek(
                "Seek via relay clip at ${formatSeekTime(targetMs)}",
            )
            return true
        }
        // Clip rejected: restore the full stream so the user is
        // never left with a dead TV, then report failure.
        DlnaRelay.noteSeek("Relay clip rejected; restoring full stream")
        DlnaRelay.clearClip()
        val full = DlnaRelay.fullUrl()
        if (full.isNotBlank()) {
            runCatching {
                runCatching { stop(device) }
                delay(250L)
                soap(
                    device.avTransportUrl, AV_TRANSPORT,
                    "SetAVTransportURI",
                    "<InstanceID>0</InstanceID>" +
                        "<CurrentURI>${escapeXml(full)}</CurrentURI>" +
                        "<CurrentURIMetaData>${escapeXml(didlMetadata(full, ext, title, posterUrl, false, durationMs, sizeBytes = DlnaRelay.probedTotalBytes, subtitleUrl = DlnaRelay.subtitleUrl()))}</CurrentURIMetaData>",
                )
                delay(300L)
                soap(
                    device.avTransportUrl, AV_TRANSPORT, "Play",
                    "<InstanceID>0</InstanceID><Speed>1</Speed>",
                )
            }
        }
        return false
    }

    /** Seek with every trick: SOAP dialects, then clip restart. */
    suspend fun seekWithFallback(
        device: Device,
        targetMs: Long,
        durationMs: Long,
        ext: String,
        title: String,
        posterUrl: String,
        fromMs: Long = -1L,
    ) {
        try {
            seekRobust(
                device, targetMs, durationMs,
                DlnaRelay.probedTotalBytes, fromMs,
            )
            return
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            if (durationMs <= 0L) throw e
        }
        val clipped = seekViaClipRestart(
            device, targetMs, durationMs, ext, title, posterUrl,
        )
        if (!clipped) {
            throw IllegalStateException(
                "The TV couldn't seek this title. " +
                    "It is still playing — try again in a moment.",
            )
        }
    }

    /** CurrentTransportState (PLAYING / PAUSED_PLAYBACK /
     *  TRANSITIONING / STOPPED / NO_MEDIA_PRESENT …). */
    suspend fun transportState(device: Device): String {
        val xml = soap(
            device.avTransportUrl, AV_TRANSPORT,
            "GetTransportInfo", "<InstanceID>0</InstanceID>",
        )
        return parseTransportState(xml)
    }

    suspend fun positionMs(device: Device): Long =
        positionInfo(device).first

    /** (positionMs, durationMs); either may be 0 when the TV omits it. */
    suspend fun positionInfo(device: Device): Pair<Long, Long> {
        val xml = soap(
            device.avTransportUrl, AV_TRANSPORT, "GetPositionInfo",
            "<InstanceID>0</InstanceID>",
        )
        return parsePositionMs(xml) to parseDurationMs(xml)
    }

    /**
     * Position/duration in whole-title terms. In relay clip
     * mode the TV reports time within the clip (or absolute
     * cluster time for MKV); DlnaRelay maps it back so resume,
     * the seeker and Continue Watching all see the real spot.
     */
    suspend fun effectivePositionInfo(
        device: Device,
    ): Pair<Long, Long> {
        val (pos, dur) = positionInfo(device)
        return DlnaRelay.mapTvPosition(pos, dur)
    }

    /** (trackSizeBytes, relByte) via X_DLNA_GetBytePositionInfo. */
    suspend fun bytePositionInfo(device: Device): Pair<Long, Long> {
        val xml = soap(
            device.avTransportUrl, AV_TRANSPORT,
            "X_DLNA_GetBytePositionInfo", "<InstanceID>0</InstanceID>",
        )
        val size = xmlTag(xml, "TrackSize").toLongOrNull() ?: 0L
        val rel = xmlTag(xml, "RelByte").toLongOrNull() ?: 0L
        return size to rel
    }

    suspend fun setVolume(device: Device, volumePercent: Int) {
        if (device.renderingControlUrl.isBlank()) {
            throw IllegalStateException("This TV doesn't expose DLNA volume control.")
        }
        soap(
            device.renderingControlUrl, RENDERING, "SetVolume",
            "<InstanceID>0</InstanceID><Channel>Master</Channel>" +
                "<DesiredVolume>${volumePercent.coerceIn(0, 100)}</DesiredVolume>",
        )
    }

    suspend fun volume(device: Device): Int {
        if (device.renderingControlUrl.isBlank()) return -1
        val xml = soap(
            device.renderingControlUrl, RENDERING, "GetVolume",
            "<InstanceID>0</InstanceID><Channel>Master</Channel>",
        )
        return parseVolume(xml)
    }
}

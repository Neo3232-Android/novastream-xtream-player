package com.neo.novastream.player

import android.content.Context
import android.net.wifi.WifiManager
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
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

    data class Device(
        val name: String,
        val location: String,
        val avTransportUrl: String,
        val renderingControlUrl: String = "",
        val manufacturer: String = "",
        val connectionManagerUrl: String = "",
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
        // Each <service> block: serviceType + controlURL.
        val serviceBlocks = Regex(
            "<(?:[^:>]+:)?service>(.*?)</(?:[^:>]+:)?service>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        ).findAll(xml).map { it.groupValues[1] }.toList()
        var avTransport = ""
        var rendering = ""
        var connectionManager = ""
        for (block in serviceBlocks) {
            val type = xmlTag(block, "serviceType")
            val control = xmlTag(block, "controlURL")
            if (control.isBlank()) continue
            when {
                type.contains("AVTransport", ignoreCase = true) ->
                    avTransport = resolveUrl(location, control)
                type.contains("RenderingControl", ignoreCase = true) ->
                    rendering = resolveUrl(location, control)
                type.contains("ConnectionManager", ignoreCase = true) ->
                    connectionManager = resolveUrl(location, control)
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
            connectionManager,
        )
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
     * OP=01 (byte-range seek) for VOD, OP=00 for live; CI=0
     * (not transcoded); FLAGS streaming + background transfer.
     * A bare "http-get:*:mime:*" left Samsung guessing and it
     * rejected MKV outright.
     */
    fun protocolInfoFor(
        url: String, ext: String, isLive: Boolean = false,
    ): String {
        val op = if (isLive) "00" else "01"
        return "http-get:*:${mimeFor(url, ext)}:" +
            "DLNA.ORG_OP=$op;DLNA.ORG_CI=0;" +
            "DLNA.ORG_FLAGS=01700000000000000000000000000000"
    }

    fun didlMetadata(
        url: String, ext: String, title: String, posterUrl: String,
        isLive: Boolean = false, durationMs: Long = 0L,
        protocolInfo: String = protocolInfoFor(url, ext, isLive),
    ): String {
        val poster = if (posterUrl.startsWith("http")) {
            "<upnp:albumArtURI dlna:profileID=\"JPEG_TN\">" +
                escapeXml(posterUrl) + "</upnp:albumArtURI>"
        } else ""
        val duration = if (!isLive && durationMs > 0L) {
            " duration=\"${formatSeekTime(durationMs)}.000\""
        } else ""
        return "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" " +
            "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
            "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\" " +
            "xmlns:dlna=\"urn:schemas-dlna-org:metadata-1-0/\">" +
            "<item id=\"0\" parentID=\"-1\" restricted=\"1\">" +
            "<dc:title>${escapeXml(title)}</dc:title>" +
            "<upnp:class>object.item.videoItem.movie</upnp:class>" +
            poster +
            "<res protocolInfo=\"${escapeXml(protocolInfo)}\"$duration>" +
            escapeXml(url) + "</res></item></DIDL-Lite>"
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
            else -> listOf(mime)
        }
        for (alias in aliases) {
            sink.firstOrNull {
                it.contains(":$alias:", ignoreCase = true)
            }?.let { return it }
        }
        return protocolInfoFor(url, ext, isLive)
    }

    /** CurrentTransportState from GetTransportInfo. */
    fun parseTransportState(xml: String): String =
        xmlTag(xml, "CurrentTransportState").uppercase()

    fun parseTransportStatus(xml: String): String =
        xmlTag(xml, "CurrentTransportStatus").uppercase()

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

    fun formatWarning(url: String, ext: String): String? = when {
        url.startsWith("file:") || url.startsWith("content:") ->
            "Downloaded files can't be sent by DLNA — the TV can't reach phone storage."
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
                                parseSsdpLocation(text)?.let(locations::add)
                            }
                    }
                }
                locations.mapNotNull { location ->
                    runCatching {
                        val request = Request.Builder().url(location).build()
                        val xml = PlaybackNetClient.newCall(request)
                            .execute().use { it.body?.string().orEmpty().take(512_000) }
                        parseDeviceDescription(location, xml)
                    }.getOrNull()
                }.distinctBy { it.avTransportUrl }
            } finally {
                runCatching { if (lock?.isHeld == true) lock.release() }
            }
        }

    private val PlaybackNetClient
        get() = com.neo.novastream.data.PlaybackNet.client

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
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful || text.contains("Fault", ignoreCase = true) &&
                    text.contains("faultstring", ignoreCase = true)
                ) {
                    throw IllegalStateException(
                        "TV rejected $action (HTTP ${response.code}). " +
                            "Format may be unsupported by this TV."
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
        val fetchUrls = listOf(relayUrl, url)
            .filter { it.isNotBlank() }.distinct()
        val attempts = fetchUrls.flatMap { fetchUrl ->
            listOf(
                fetchUrl to didlMetadata(
                    fetchUrl, ext, title, posterUrl, isLive,
                    durationMs, advertised,
                ),
                fetchUrl to "",
            )
        }.distinct()
        var lastError: Exception? = null
        for ((fetchUrl, metadata) in attempts) {
            try {
                // Clear any previous (errored) transport first;
                // Samsung keeps the error dialog state otherwise.
                runCatching { stop(device) }
                delay(250L)
                soap(
                    device.avTransportUrl, AV_TRANSPORT,
                    "SetAVTransportURI",
                    "<InstanceID>0</InstanceID>" +
                        "<CurrentURI>${escapeXml(fetchUrl)}</CurrentURI>" +
                        "<CurrentURIMetaData>${escapeXml(metadata)}" +
                        "</CurrentURIMetaData>",
                )
                delay(300L)
                soap(
                    device.avTransportUrl, AV_TRANSPORT, "Play",
                    "<InstanceID>0</InstanceID><Speed>1</Speed>",
                )
                if (awaitPlaying(device)) {
                    if (isLive || startMs <= 5_000L) return true
                    if (runCatching {
                            seekRobust(
                                device, startMs, durationMs,
                                DlnaRelay.probedTotalBytes,
                            )
                        }.isSuccess
                    ) {
                        return true
                    }
                    delay(1_500L)
                    return runCatching {
                        seekRobust(
                            device, startMs, durationMs,
                            DlnaRelay.probedTotalBytes,
                        )
                    }.isSuccess
                }
                lastError = IllegalStateException(
                    "TV couldn't play this format over DLNA."
                )
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                lastError = e
            }
        }
        throw IllegalStateException(
            "TV rejected this title over DLNA. Check the relay " +
                "diagnostics below — if the TV fetched megabytes " +
                "then stopped, this copy's codec/container " +
                "doesn't suit the TV; try an MP4/FHD copy. (" +
                (lastError?.message ?: "unknown") + ")"
        )
    }

    /**
     * True once the TV reports PLAYING (or is clearly buffering
     * toward it); false when it errors/stops. Without this the
     * app claimed success while the TV showed its error dialog.
     */
    private suspend fun awaitPlaying(device: Device): Boolean {
        var sawTransition = false
        repeat(14) {
            delay(500L)
            val xml = runCatching {
                soap(
                    device.avTransportUrl, AV_TRANSPORT,
                    "GetTransportInfo", "<InstanceID>0</InstanceID>",
                )
            }.getOrNull() ?: return@repeat
            val state = parseTransportState(xml)
            val status = parseTransportStatus(xml)
            when {
                state == "PLAYING" -> return true
                status.contains("ERROR") -> return false
                state == "TRANSITIONING" -> sawTransition = true
                state == "STOPPED" && sawTransition -> return false
                state == "PAUSED_PLAYBACK" -> return true
            }
        }
        // Still transitioning after ~7s: slow server, give it the
        // benefit of the doubt rather than restarting playback.
        return sawTransition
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
     * Seek that actually works on picky TVs (v1.2.96).
     * Mohammed's Samsung 7 Series answered the plain REL_TIME
     * Seek with HTTP 500, so ±10s did nothing. Renderers differ
     * in what they accept, so try the known dialects in order —
     * padded REL_TIME, fractional REL_TIME, ABS_TIME, DLNA byte
     * seek (X_DLNA_REL_BYTE, offset from duration/size), then
     * pause→seek→play — and verify via GetPositionInfo that the
     * position really moved near the target before claiming
     * success. Throws only when every dialect failed.
     */
    suspend fun seekRobust(
        device: Device,
        targetMs: Long,
        durationMs: Long = 0L,
        totalBytes: Long = 0L,
    ) {
        val target = targetMs.coerceAtLeast(0L)
        val attempts = mutableListOf<Pair<String, String>>()
        attempts += "REL_TIME" to formatSeekTimePadded(target)
        attempts += "REL_TIME" to "${formatSeekTime(target)}.000"
        attempts += "ABS_TIME" to formatSeekTimePadded(target)
        if (durationMs > 0L && totalBytes > 0L) {
            val byteOffset = (totalBytes.toDouble() *
                target.toDouble() / durationMs.toDouble()).toLong()
                .coerceIn(0L, totalBytes - 1)
            attempts += "X_DLNA_REL_BYTE" to byteOffset.toString()
        }
        var lastError: Exception? = null
        for ((unit, value) in attempts) {
            try {
                soap(
                    device.avTransportUrl, AV_TRANSPORT, "Seek",
                    "<InstanceID>0</InstanceID><Unit>$unit</Unit>" +
                        "<Target>$value</Target>",
                )
                if (awaitPositionNear(device, target)) return
                // Accepted but didn't move: try the next dialect.
                lastError = IllegalStateException(
                    "TV accepted $unit seek but did not move",
                )
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                lastError = e
            }
        }
        // Last resort: some renderers only seek while paused.
        try {
            runCatching { pause(device) }
            delay(300L)
            soap(
                device.avTransportUrl, AV_TRANSPORT, "Seek",
                "<InstanceID>0</InstanceID><Unit>REL_TIME</Unit>" +
                    "<Target>${formatSeekTimePadded(target)}</Target>",
            )
            runCatching { resume(device) }
            if (awaitPositionNear(device, target)) return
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

    /** True when the TV's reported position lands near [targetMs]. */
    private suspend fun awaitPositionNear(
        device: Device,
        targetMs: Long,
    ): Boolean {
        repeat(4) {
            delay(600L)
            val pos = runCatching { positionMs(device) }
                .getOrDefault(-1L)
            if (pos >= 0L &&
                kotlin.math.abs(pos - targetMs) <= 20_000L
            ) {
                return true
            }
        }
        return false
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

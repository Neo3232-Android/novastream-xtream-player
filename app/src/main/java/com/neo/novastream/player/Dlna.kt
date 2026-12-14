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
import kotlinx.coroutines.invokeOnCancellation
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
        for (block in serviceBlocks) {
            val type = xmlTag(block, "serviceType")
            val control = xmlTag(block, "controlURL")
            if (control.isBlank()) continue
            when {
                type.contains("AVTransport", ignoreCase = true) ->
                    avTransport = resolveUrl(location, control)
                type.contains("RenderingControl", ignoreCase = true) ->
                    rendering = resolveUrl(location, control)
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
        return Device(name, location, avTransport, rendering, manufacturer)
    }

    fun escapeXml(value: String): String = value
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&apos;")

    fun protocolInfoFor(url: String, ext: String): String {
        val mime = when {
            url.contains(".m3u8", true) -> "application/x-mpegURL"
            url.contains(".mkv", true) || ext.equals("mkv", true) ->
                "video/x-matroska"
            url.contains(".ts", true) || ext.equals("ts", true) -> "video/mp2t"
            url.contains(".webm", true) -> "video/webm"
            else -> "video/mp4"
        }
        return "http-get:*:$mime:*"
    }

    fun didlMetadata(
        url: String, ext: String, title: String, posterUrl: String,
    ): String {
        val poster = if (posterUrl.startsWith("http")) {
            "<upnp:albumArtURI>${escapeXml(posterUrl)}</upnp:albumArtURI>"
        } else ""
        return "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" " +
            "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
            "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">" +
            "<item id=\"0\" parentID=\"-1\" restricted=\"1\">" +
            "<dc:title>${escapeXml(title)}</dc:title>" +
            "<upnp:class>object.item.videoItem</upnp:class>" + poster +
            "<res protocolInfo=\"${protocolInfoFor(url, ext)}\">" +
            escapeXml(url) + "</res></item></DIDL-Lite>"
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
            ?.invokeOnCancellation { runCatching { call.cancel() } }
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
        ext: String,
        title: String,
        posterUrl: String,
        startMs: Long,
        isLive: Boolean,
    ): Boolean {
        soap(
            device.avTransportUrl, AV_TRANSPORT, "SetAVTransportURI",
            "<InstanceID>0</InstanceID>" +
                "<CurrentURI>${escapeXml(url)}</CurrentURI>" +
                "<CurrentURIMetaData>" +
                escapeXml(didlMetadata(url, ext, title, posterUrl)) +
                "</CurrentURIMetaData>",
        )
        soap(
            device.avTransportUrl, AV_TRANSPORT, "Play",
            "<InstanceID>0</InstanceID><Speed>1</Speed>",
        )
        if (isLive || startMs <= 5_000L) return true
        if (runCatching { seek(device, startMs) }.isSuccess) return true
        delay(1_500L)
        return runCatching { seek(device, startMs) }.isSuccess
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

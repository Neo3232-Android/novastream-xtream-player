package com.neo.novastream.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.net.URLEncoder

/**
 * Stalker / Ministra (MAG portal) client logic (audit P2,
 * subset G): MAC handling, portal endpoint derivation, request
 * descriptors and tolerant response parsers. Pure logic only —
 * the parent owns HTTP (OkHttp, like XtreamApi), persistence
 * (a future ProfileType.STALKER + encrypted MAC/token in Store)
 * and UI. Nothing here stores or logs a MAC or token; both are
 * passed in per call and [maskedMac] is the only form fit for
 * diagnostics.
 *
 * Protocol shape (public MAG/Stalker behaviour): every call is
 * a GET on `<portal>/server/load.php?type=…&action=…&
 * JsHttpRequest=1-xml` with a `mac=…` cookie and a MAG
 * user-agent; `handshake` returns a bearer token used as
 * `Authorization: Bearer …` afterwards; replies wrap payloads
 * in `{"js": …}`. Channel `cmd` values are NOT playable URLs —
 * they must be exchanged via `create_link` at play time, and
 * the returned link is short-lived/tokenised, so it must never
 * be persisted in the catalog cache (hence [toStreamItem]
 * leaves directUrl empty and the player resolves on demand).
 */
object StalkerPortal {

    // ---------------------------------------------------------- MAC

    /** Canonical "AA:BB:CC:DD:EE:FF" from colon/dash/dot/bare
     *  input, or null when it is not a 48-bit hex MAC. */
    fun normalizeMac(raw: String): String? {
        val hex = raw.trim().replace(Regex("[:\\-.\\s]"), "").uppercase()
        if (hex.length != 12 || hex.any { it !in "0123456789ABCDEF" }) {
            return null
        }
        // All-zero and broadcast are never a real subscription MAC.
        if (hex.all { it == '0' } || hex.all { it == 'F' }) return null
        return hex.chunked(2).joinToString(":")
    }

    fun isValidMac(raw: String): Boolean = normalizeMac(raw) != null

    /** "AA:BB:••:••:••:FF" — the only MAC form for logs/UI hints. */
    fun maskedMac(raw: String): String {
        val mac = normalizeMac(raw) ?: return "••:••:••:••:••:••"
        val parts = mac.split(":")
        return "${parts[0]}:${parts[1]}:••:••:••:${parts[5]}"
    }

    // ---------------------------------------------------------- endpoints

    /**
     * Candidate load.php endpoints for a user-entered portal
     * address, most specific first. Accepts a bare host, a
     * `/stalker_portal` path, a full load.php/portal.php URL, or
     * the common `/c/` web-player path. Returns empty for input
     * that is not an http(s) URL. The parent tries candidates in
     * order with handshake and keeps the first that answers.
     */
    fun endpointCandidates(portalUrl: String): List<String> {
        var base = portalUrl.trim().trimEnd('/')
        if (!base.startsWith("http://", true) &&
            !base.startsWith("https://", true)
        ) {
            return emptyList()
        }
        base = base.substringBefore('?').trimEnd('/')
        val lower = base.lowercase()
        return when {
            lower.endsWith("/server/load.php") ||
                lower.endsWith("/portal.php") -> listOf(base)
            lower.endsWith("/stalker_portal") ->
                listOf("$base/server/load.php")
            lower.endsWith("/c") -> listOf(
                base.dropLast(2) + "/stalker_portal/server/load.php",
                base.dropLast(2) + "/portal.php",
            )
            else -> listOf(
                "$base/stalker_portal/server/load.php",
                "$base/portal.php",
            )
        }.distinct()
    }

    // ---------------------------------------------------------- requests

    /** One portal call, ready for the parent's HTTP client.
     *  Headers carry the MAC/token: never log a descriptor. */
    data class Request(
        val url: String,
        val headers: Map<String, String>,
    )

    private const val MAG_USER_AGENT =
        "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 " +
            "(KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"
    private const val MAG_X_USER_AGENT = "Model: MAG250; Link: Ethernet"

    private fun build(
        endpoint: String,
        mac: String,
        token: String,
        params: List<Pair<String, String>>,
        language: String = "en",
        timezone: String = "UTC",
    ): Request? {
        val normalizedMac = normalizeMac(mac) ?: return null
        if (endpoint.isBlank()) return null
        val query = (params + ("JsHttpRequest" to "1-xml"))
            .joinToString("&") { (key, value) ->
                "${encode(key)}=${encode(value)}"
            }
        val headers = LinkedHashMap<String, String>()
        headers["User-Agent"] = MAG_USER_AGENT
        headers["X-User-Agent"] = MAG_X_USER_AGENT
        headers["Cookie"] =
            "mac=$normalizedMac; stb_lang=$language; timezone=$timezone"
        if (token.isNotBlank()) headers["Authorization"] = "Bearer $token"
        return Request("$endpoint?$query", headers)
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8")

    /** Step 1: exchange the MAC for a bearer token. */
    fun handshakeRequest(endpoint: String, mac: String): Request? = build(
        endpoint, mac, token = "",
        params = listOf(
            "type" to "stb", "action" to "handshake", "token" to "",
        ),
    )

    /** Step 2: profile/account check with the handshake token. */
    fun profileRequest(endpoint: String, mac: String, token: String): Request? =
        build(
            endpoint, mac, token,
            params = listOf(
                "type" to "stb", "action" to "get_profile",
                "hd" to "1", "stb_type" to "MAG250",
                "image_version" to "218", "video_out" to "hdmi",
                "auth_second_step" to "1", "not_valid_token" to "0",
            ),
        )

    fun genresRequest(endpoint: String, mac: String, token: String): Request? =
        build(
            endpoint, mac, token,
            params = listOf("type" to "itv", "action" to "get_genres"),
        )

    fun channelsRequest(endpoint: String, mac: String, token: String): Request? =
        build(
            endpoint, mac, token,
            params = listOf("type" to "itv", "action" to "get_all_channels"),
        )

    /** Exchange a channel/VOD `cmd` for a playable link, at play
     *  time only — the result expires and must not be cached. */
    fun createLinkRequest(
        endpoint: String,
        mac: String,
        token: String,
        cmd: String,
        isVod: Boolean = false,
    ): Request? {
        if (cmd.isBlank()) return null
        return build(
            endpoint, mac, token,
            params = listOf(
                "type" to if (isVod) "vod" else "itv",
                "action" to "create_link",
                "cmd" to cmd,
                "series" to "",
                "forced_storage" to "undefined",
                "disable_ad" to "0",
                "download" to "0",
                "force_ch_link_check" to "0",
            ),
        )
    }

    fun shortEpgRequest(
        endpoint: String,
        mac: String,
        token: String,
        channelId: String,
    ): Request? {
        if (channelId.isBlank()) return null
        return build(
            endpoint, mac, token,
            params = listOf(
                "type" to "itv", "action" to "get_short_epg",
                "ch_id" to channelId,
            ),
        )
    }

    // ---------------------------------------------------------- responses

    enum class PortalError { NONE, AUTH_FAILED, TOKEN_EXPIRED, BAD_RESPONSE }

    /** Unwrap `{"js": …}`; also classify the plain-text auth
     *  failures portals return instead of JSON. */
    fun parseEnvelope(body: String): Pair<JsonObject?, PortalError> {
        val text = body.trim()
        val lower = text.lowercase()
        if ("authorization failed" in lower ||
            "access denied" in lower ||
            ("blocked" in lower && "mac" in lower)
        ) {
            return null to PortalError.AUTH_FAILED
        }
        val root = JsonUtil.parseOrNull(text) as? JsonObject
            ?: return null to PortalError.BAD_RESPONSE
        val js = root["js"]
        val jsObject = js as? JsonObject
        if (jsObject != null) {
            val error = with(JsonUtil) { jsObject.str("error") }.lowercase()
            if ("token" in error &&
                ("expired" in error || "invalid" in error)
            ) {
                return null to PortalError.TOKEN_EXPIRED
            }
            return jsObject to PortalError.NONE
        }
        // Some actions answer {"js":[...]} — wrap so callers have
        // one shape; the array rides under "data".
        if (js is JsonArray) {
            return JsonObject(mapOf("data" to js)) to PortalError.NONE
        }
        return null to PortalError.BAD_RESPONSE
    }

    /** Handshake token from a parseEnvelope payload ("" = none). */
    fun parseToken(js: JsonObject?): String =
        with(JsonUtil) { js.str("token") }

    data class StalkerProfile(
        val id: String,
        val name: String,
        val status: String,
        val tariffPlan: String,
        val expiryEpochSec: Long,
    )

    fun parseProfile(js: JsonObject?): StalkerProfile? {
        if (js == null) return null
        return with(JsonUtil) {
            StalkerProfile(
                id = js.firstStr("id", "login"),
                name = js.firstStr("name", "fname", "login"),
                status = js.firstStr("status", "account_status"),
                tariffPlan = js.firstStr("tariff_plan", "tariff"),
                expiryEpochSec = js.long("end_date").takeIf { it > 0 }
                    ?: js.long("expire_billing_date"),
            )
        }
    }

    data class StalkerGenre(val id: String, val name: String)

    fun parseGenres(js: JsonObject?): List<StalkerGenre> {
        val data = js?.get("data") as? JsonArray ?: return emptyList()
        return data.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            with(JsonUtil) {
                val id = obj.str("id")
                val name = obj.firstStr("title", "name")
                if (id.isBlank() || name.isBlank()) null
                else StalkerGenre(id, name)
            }
        }
    }

    data class StalkerChannel(
        val id: String,
        val name: String,
        val number: Int,
        val genreId: String,
        val logoUrl: String,
        /** Opaque portal command; exchange via create_link at
         *  play time. Never a persistable stream URL. */
        val cmd: String,
        val archiveAvailable: Boolean,
        val archiveDays: Int,
    ) {
        /** Catalog item for the existing grids. directUrl stays
         *  empty on purpose (see class doc); the player must
         *  resolve [cmd] through create_link when played. */
        fun toStreamItem(): StreamItem = StreamItem(
            id = "stalker:$id",
            name = name,
            icon = logoUrl,
            categoryId = genreId,
            type = ContentType.LIVE,
            tvArchive = archiveAvailable,
            archiveDurationDays = archiveDays,
            epgChannelId = id,
        )
    }

    fun parseChannels(js: JsonObject?): List<StalkerChannel> {
        val data = js?.get("data") as? JsonArray ?: return emptyList()
        return data.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            with(JsonUtil) {
                val id = obj.str("id")
                val name = obj.firstStr("name", "title")
                val cmd = obj.str("cmd")
                if (id.isBlank() || name.isBlank() || cmd.isBlank()) {
                    null
                } else {
                    StalkerChannel(
                        id = id,
                        name = name,
                        number = obj.int("number"),
                        genreId = obj.firstStr("tv_genre_id", "genre_id"),
                        logoUrl = obj.firstStr("logo", "icon"),
                        cmd = cmd,
                        archiveAvailable = obj.bool("enable_tv_archive") ||
                            obj.bool("tv_archive"),
                        archiveDays = obj.int("tv_archive_duration"),
                    )
                }
            }
        }.sortedWith(compareBy({ it.number }, { CatalogQuery.nameSortKey(it.name) }))
    }

    /**
     * Playable URL from a create_link payload. Portal cmds look
     * like "ffmpeg http://…", "auto http://…" or a bare URL;
     * anything without an http(s) URL yields "".
     */
    fun parseCreatedLink(js: JsonObject?): String {
        val cmd = with(JsonUtil) { js.str("cmd") }
        return extractStreamUrl(cmd)
    }

    fun extractStreamUrl(cmd: String): String {
        val match = Regex("""https?://\S+""").find(cmd) ?: return ""
        // Trailing portal parameters after the URL are not part
        // of it when space-separated; \S+ already stopped there.
        return match.value.trimEnd('"', '\'')
    }

    /** Short-EPG payload -> the app's EpgProgram list. */
    fun parseShortEpg(js: JsonObject?): List<EpgProgram> {
        val data = js?.get("data") as? JsonArray ?: return emptyList()
        return data.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            with(JsonUtil) {
                var start = obj.long("start_timestamp")
                var end = obj.long("stop_timestamp")
                    .takeIf { it > 0 } ?: obj.long("end_timestamp")
                if (start > 10_000_000_000L) start /= 1000
                if (end > 10_000_000_000L) end /= 1000
                val title = obj.firstStr("name", "title")
                if (title.isBlank() || end <= start) {
                    null
                } else {
                    EpgProgram(
                        title = title,
                        description = obj.firstStr("descr", "description"),
                        start = start,
                        end = end,
                    )
                }
            }
        }.sortedBy { it.start }
    }
}

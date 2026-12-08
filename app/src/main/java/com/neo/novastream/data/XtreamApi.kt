package com.neo.novastream.data

import com.neo.novastream.data.JsonUtil.arr
import com.neo.novastream.data.JsonUtil.bool
import com.neo.novastream.data.JsonUtil.double
import com.neo.novastream.data.JsonUtil.firstStr
import com.neo.novastream.data.JsonUtil.int
import com.neo.novastream.data.JsonUtil.long
import com.neo.novastream.data.JsonUtil.obj
import com.neo.novastream.data.JsonUtil.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

class ApiException(message: String) : Exception(message)

/**
 * Xtream Codes player_api.php client + M3U playlist parser.
 * Credentials are only ever sent to the server the user entered, and are never logged.
 */
class XtreamApi(private val userAgent: String) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    companion object {
        /** Normalize a user-entered server into scheme://host[:port] with no trailing slash. */
        fun normalizeServer(raw: String): String {
            var s = raw.trim().trimEnd('/')
            if (s.isEmpty()) return ""
            if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) {
                s = "http://$s"
            }
            // Strip any path the user pasted (e.g. /player_api.php or /c/)
            val url = s.toHttpUrlOrNull() ?: return s
            val portPart = if ((url.scheme == "http" && url.port != 80) ||
                (url.scheme == "https" && url.port != 443)
            ) ":${url.port}" else ""
            return "${url.scheme}://${url.host}$portPart"
        }

        fun liveUrl(profile: Profile, password: String, streamId: String, format: StreamFormat): String {
            val ext = if (format == StreamFormat.TS) "ts" else "m3u8"
            return "${normalizeServer(profile.server)}/live/${enc(profile.username)}/${enc(password)}/$streamId.$ext"
        }

        fun movieUrl(profile: Profile, password: String, streamId: String, ext: String): String =
            "${normalizeServer(profile.server)}/movie/${enc(profile.username)}/${enc(password)}/$streamId.${ext.ifBlank { "mp4" }}"

        fun episodeUrl(profile: Profile, password: String, episodeId: String, ext: String): String =
            "${normalizeServer(profile.server)}/series/${enc(profile.username)}/${enc(password)}/$episodeId.${ext.ifBlank { "mp4" }}"

        /** Catch-up (timeshift) URL for archive channels. */
        fun timeshiftUrl(
            profile: Profile,
            password: String,
            streamId: String,
            startEpochSec: Long,
            durationMinutes: Int,
        ): String {
            val fmt = SimpleDateFormat("yyyy-MM-dd:HH-mm", Locale.US)
            fmt.timeZone = TimeZone.getDefault()
            val start = fmt.format(Date(startEpochSec * 1000))
            return "${normalizeServer(profile.server)}/timeshift/${enc(profile.username)}/${enc(password)}/$durationMinutes/$start/$streamId.ts"
        }

        private fun enc(s: String): String =
            URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    }

    private suspend fun getText(url: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "application/json, text/plain, */*")
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw ApiException("Server returned HTTP ${response.code}")
            }
            body
        }
    }

    private fun apiUrl(profile: Profile, password: String, action: String?, extra: Map<String, String> = emptyMap()): String {
        val base = normalizeServer(profile.server)
        val sb = StringBuilder("$base/player_api.php?username=${enc(profile.username)}&password=${enc(password)}")
        if (action != null) sb.append("&action=").append(action)
        for ((k, v) in extra) sb.append("&").append(k).append("=").append(enc(v))
        return sb.toString()
    }

    private suspend fun apiJson(profile: Profile, password: String, action: String?, extra: Map<String, String> = emptyMap()) =
        JsonUtil.parseOrNull(getText(apiUrl(profile, password, action, extra)))
            ?: throw ApiException("Server did not return valid data. Check the server address.")

    /** Authenticate and return account info. Throws ApiException with a readable message. */
    suspend fun authenticate(profile: Profile, password: String): AccountInfo {
        val root = apiJson(profile, password, null).obj()
            ?: throw ApiException("Unexpected response from server")
        val userInfo = root["user_info"].obj()
            ?: throw ApiException("Login failed — check username and password")
        val auth = userInfo.int("auth")
        if (auth == 0) throw ApiException("Login failed — check username and password")
        return AccountInfo(
            status = userInfo.str("status"),
            expDate = userInfo.long("exp_date"),
            maxConnections = userInfo.int("max_connections"),
            activeConnections = userInfo.int("active_cons"),
            isTrial = userInfo.bool("is_trial"),
            createdAt = userInfo.long("created_at"),
        )
    }

    internal fun parseCategories(arr: JsonArray, type: ContentType): List<Category> =
        arr.mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            val id = o.firstStr("category_id", "id")
            val name = o.str("category_name")
            if (id.isBlank() || name.isBlank()) null else Category(id, name, type)
        }

    internal fun parseStreams(arr: JsonArray, type: ContentType): List<StreamItem> =
        arr.mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            val id = when (type) {
                ContentType.SERIES -> o.firstStr("series_id", "stream_id", "id")
                else -> o.firstStr("stream_id", "id")
            }
            val name = o.str("name")
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            StreamItem(
                id = id,
                name = name,
                icon = o.firstStr("stream_icon", "cover", "movie_image"),
                categoryId = o.str("category_id"),
                type = type,
                ext = o.str("container_extension"),
                rating = o.double("rating"),
                added = o.long("added"),
                plot = o.str("plot"),
                cast = o.str("cast"),
                director = o.str("director"),
                genre = o.str("genre"),
                releaseDate = o.firstStr("releaseDate", "release_date"),
                trailer = o.str("youtube_trailer"),
                tvArchive = o.bool("tv_archive"),
                archiveDurationDays = o.int("tv_archive_duration"),
                epgChannelId = o.str("epg_channel_id"),
            )
        }

    /** Fetch the whole catalog (categories + streams for live/VOD/series). */
    suspend fun fetchCatalog(profile: Profile, password: String): Catalog {
        val account = authenticate(profile, password)
        val liveCats = parseCategories(
            apiJson(profile, password, "get_live_categories").arr(), ContentType.LIVE
        )
        val vodCats = parseCategories(
            apiJson(profile, password, "get_vod_categories").arr(), ContentType.VOD
        )
        val seriesCats = parseCategories(
            apiJson(profile, password, "get_series_categories").arr(), ContentType.SERIES
        )
        val live = parseStreams(
            apiJson(profile, password, "get_live_streams").arr(), ContentType.LIVE
        )
        val vod = parseStreams(
            apiJson(profile, password, "get_vod_streams").arr(), ContentType.VOD
        )
        val series = parseStreams(
            apiJson(profile, password, "get_series").arr(), ContentType.SERIES
        )
        return Catalog(
            liveCategories = liveCats,
            vodCategories = vodCats,
            seriesCategories = seriesCats,
            live = live,
            vod = vod,
            series = series,
            account = account,
            fetchedAt = System.currentTimeMillis(),
        )
    }

    /** Enrich a movie with plot/cast/etc from get_vod_info. */
    suspend fun vodInfo(profile: Profile, password: String, item: StreamItem): StreamItem {
        val root = apiJson(profile, password, "get_vod_info", mapOf("vod_id" to item.id)).obj()
            ?: return item
        val info = root["info"].obj() ?: return item
        return item.copy(
            plot = info.str("plot").ifBlank { item.plot },
            cast = info.str("cast").ifBlank { item.cast },
            director = info.str("director").ifBlank { item.director },
            genre = info.str("genre").ifBlank { item.genre },
            releaseDate = info.firstStr("releasedate", "release_date").ifBlank { item.releaseDate },
            rating = info.double("rating").takeIf { it > 0 } ?: item.rating,
            durationSecs = info.long("duration_secs"),
            trailer = info.str("youtube_trailer").ifBlank { item.trailer },
            icon = info.firstStr("movie_image", "cover_big").ifBlank { item.icon },
        )
    }

    suspend fun seriesInfo(profile: Profile, password: String, item: StreamItem): SeriesDetail {
        val root = apiJson(profile, password, "get_series_info", mapOf("series_id" to item.id)).obj()
            ?: throw ApiException("Could not load series info")
        val info = root["info"].obj()
        val enriched = if (info != null) item.copy(
            plot = info.str("plot").ifBlank { item.plot },
            cast = info.str("cast").ifBlank { item.cast },
            director = info.str("director").ifBlank { item.director },
            genre = info.str("genre").ifBlank { item.genre },
            releaseDate = info.firstStr("releaseDate", "release_date").ifBlank { item.releaseDate },
            rating = info.double("rating").takeIf { it > 0 } ?: item.rating,
            trailer = info.str("youtube_trailer").ifBlank { item.trailer },
            icon = info.firstStr("cover", "cover_big").ifBlank { item.icon },
        ) else item

        val episodes = mutableListOf<Episode>()
        val seasonsSet = sortedSetOf<Int>()
        val episodesObj = root["episodes"].obj()
        if (episodesObj != null) {
            for ((seasonKey, seasonEl) in episodesObj) {
                val seasonNum = seasonKey.toIntOrNull() ?: continue
                seasonsSet.add(seasonNum)
                for (epEl in seasonEl.arr()) {
                    val o = epEl.obj() ?: continue
                    val epInfo = o["info"].obj()
                    episodes.add(
                        Episode(
                            id = o.str("id"),
                            title = o.str("title").ifBlank { "Episode ${o.int("episode_num")}" },
                            season = o.int("season").takeIf { it > 0 } ?: seasonNum,
                            episodeNum = o.int("episode_num"),
                            ext = o.str("container_extension").ifBlank { "mp4" },
                            plot = epInfo?.str("plot").orEmpty(),
                            durationSecs = epInfo?.long("duration_secs") ?: 0L,
                            icon = epInfo?.firstStr("movie_image", "cover_big").orEmpty(),
                            releaseDate = epInfo?.firstStr("releasedate", "release_date").orEmpty(),
                            rating = epInfo?.double("rating") ?: 0.0,
                        )
                    )
                }
            }
        }
        // Some panels return seasons metadata without episode groupings.
        root["seasons"].arr().forEach { el ->
            el.obj()?.int("season_number")?.takeIf { it > 0 }?.let { seasonsSet.add(it) }
        }
        return SeriesDetail(
            item = enriched,
            seasons = seasonsSet.toList(),
            episodes = episodes.sortedWith(compareBy({ it.season }, { it.episodeNum })),
        )
    }

    internal fun decodeEpgText(raw: String): String {
        if (raw.isBlank()) return ""
        return try {
            val decoded = String(java.util.Base64.getMimeDecoder().decode(raw), Charsets.UTF_8)
            // Guard against plain (non-base64) text that happens to decode to garbage.
            if (decoded.any { it.code < 9 }) raw else decoded.trim()
        } catch (e: Exception) {
            raw
        }
    }

    internal fun parseEpg(listings: JsonArray): List<EpgProgram> =
        listings.mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            val start = o.long("start_timestamp").takeIf { it > 0 }
                ?: parseEpgDate(o.str("start"))
            val end = o.long("stop_timestamp").takeIf { it > 0 }
                ?: parseEpgDate(o.str("end"))
            EpgProgram(
                title = decodeEpgText(o.str("title")).ifBlank { "No information" },
                description = decodeEpgText(o.str("description")),
                start = start,
                end = end,
            )
        }.sortedBy { it.start }

    private fun parseEpgDate(raw: String): Long {
        if (raw.isBlank()) return 0L
        val formats = listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm")
        for (f in formats) {
            try {
                val sdf = SimpleDateFormat(f, Locale.US)
                return (sdf.parse(raw)?.time ?: 0L) / 1000
            } catch (e: Exception) {
                // try next
            }
        }
        return 0L
    }

    /** Short EPG (now/next) for a live channel. */
    suspend fun shortEpg(profile: Profile, password: String, streamId: String, limit: Int = 4): List<EpgProgram> {
        val root = apiJson(
            profile, password, "get_short_epg",
            mapOf("stream_id" to streamId, "limit" to limit.toString())
        ).obj() ?: return emptyList()
        return parseEpg(root["epg_listings"].arr())
    }

    /** Full EPG table for a live channel. */
    suspend fun fullEpg(profile: Profile, password: String, streamId: String): List<EpgProgram> {
        val root = apiJson(
            profile, password, "get_simple_data_table",
            mapOf("stream_id" to streamId)
        ).obj() ?: return emptyList()
        return parseEpg(root["epg_listings"].arr())
    }

    // ---- M3U ----

    suspend fun fetchM3u(url: String): Catalog {
        val text = getText(url)
        return parseM3u(text)
    }

    fun parseM3u(text: String): Catalog {
        val items = mutableListOf<StreamItem>()
        val categoryNames = linkedSetOf<String>()
        var pendingName = ""
        var pendingLogo = ""
        var pendingGroup = ""
        var pendingTvgId = ""
        var index = 0
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    pendingName = line.substringAfterLast(',').trim()
                    pendingLogo = attr(line, "tvg-logo")
                    pendingGroup = attr(line, "group-title")
                    pendingTvgId = attr(line, "tvg-id")
                    if (pendingName.isBlank()) pendingName = attr(line, "tvg-name")
                }
                line.isNotEmpty() && !line.startsWith("#") -> {
                    val group = pendingGroup.ifBlank { "Playlist" }
                    categoryNames.add(group)
                    items.add(
                        StreamItem(
                            id = "m3u_${index++}",
                            name = pendingName.ifBlank { "Channel $index" },
                            icon = pendingLogo,
                            categoryId = group,
                            type = ContentType.LIVE,
                            directUrl = line,
                            epgChannelId = pendingTvgId,
                        )
                    )
                    pendingName = ""; pendingLogo = ""; pendingGroup = ""; pendingTvgId = ""
                }
            }
        }
        if (items.isEmpty()) throw ApiException("No channels found in that playlist")
        return Catalog(
            liveCategories = categoryNames.map { Category(it, it, ContentType.LIVE) },
            live = items,
            fetchedAt = System.currentTimeMillis(),
        )
    }

    private fun attr(line: String, name: String): String {
        val regex = Regex("""$name="([^"]*)"""", RegexOption.IGNORE_CASE)
        return regex.find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }
}

package com.neo.novastream.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** One YouTube trailer candidate. */
data class TrailerCandidate(
    val videoId: String,
    val title: String = "",
    val channel: String = "",
    val durationSecs: Long = 0L,
    /** True when this id came from the Xtream server's youtube_trailer. */
    val fromServer: Boolean = false,
)

/**
 * Finds the RIGHT official trailer, played in-app via embed.
 *
 * No YouTube API key: search "<title> <year> official trailer" through
 * public Invidious instances, then YouTube search HTML, merge with the
 * server-provided youtube_trailer id (verified via oEmbed), and rank:
 * "official trailer" + exact title/year + studio channels win; scenes,
 * clips, interviews, featurettes, reviews, reactions and fan-made
 * videos are rejected outright. Teasers rank far below real trailers.
 */
object TrailerSearch {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private const val UA =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36 Streamora/1.2.10"

    private val invidiousInstances = listOf(
        "invidious.materialio.us",
        "inv.nadeko.net",
        "invidious.nerdvpn.de",
        "yt.artemislena.eu",
    )

    private val videoIdRegex = Regex("""[A-Za-z0-9_-]{11}""")

    /** Extract a YouTube video id from an id, watch URL, or embed URL. */
    fun extractVideoId(raw: String): String {
        val text = raw.trim()
        if (text.matches(videoIdRegex)) return text
        val patterns = listOf(
            Regex("""[?&]v=([A-Za-z0-9_-]{11})"""),
            Regex("""youtu\.be/([A-Za-z0-9_-]{11})"""),
            Regex("""youtube\.com/embed/([A-Za-z0-9_-]{11})"""),
            Regex("""youtube\.com/shorts/([A-Za-z0-9_-]{11})"""),
        )
        for (pattern in patterns) {
            pattern.find(text)?.groupValues?.getOrNull(1)?.let { return it }
        }
        return ""
    }

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun getText(url: String): String? {
        val request = Request.Builder().url(url).header("User-Agent", UA)
            .header("Accept-Language", "en-US,en;q=0.9").build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null
                else response.body?.string()?.takeIf { it.isNotBlank() }
            }
        }.getOrNull()
    }

    /**
     * Ranked official-trailer candidates for a title. Empty when nothing
     * plausible is found (caller shows an in-app message, never leaves
     * the app). Never throws.
     */
    suspend fun findTrailers(
        title: String,
        year: Int?,
        serverTrailer: String,
    ): List<TrailerCandidate> = withContext(Dispatchers.IO) {
        val cleanTitle = CatalogQuery.titleKey(title)
            .split(' ').joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
            .ifBlank { title.trim() }
        val query = buildString {
            append(cleanTitle)
            if (year != null) append(' ').append(year)
            append(" official trailer")
        }
        val found = LinkedHashMap<String, TrailerCandidate>()
        // 1) Invidious search instances (first that answers wins).
        for (host in invidiousInstances) {
            val body = getText(
                "https://$host/api/v1/search?q=" + enc(query) + "&type=video"
            ) ?: continue
            val parsed = parseInvidious(body)
            if (parsed.isNotEmpty()) {
                parsed.forEach { found.putIfAbsent(it.videoId, it) }
                break
            }
        }
        // 2) YouTube search HTML (works on-device even when instances die).
        if (found.isEmpty()) {
            getText(
                "https://www.youtube.com/results?search_query=" + enc(query)
            )?.let { html ->
                parseYouTubeHtml(html).forEach { found.putIfAbsent(it.videoId, it) }
            }
        }
        // 3) Server-provided id, verified/ranked like the rest.
        val serverId = extractVideoId(serverTrailer)
        if (serverId.isNotBlank() && serverId !in found) {
            val meta = oEmbed(serverId)
            found[serverId] = TrailerCandidate(
                videoId = serverId,
                title = meta?.first.orEmpty(),
                channel = meta?.second.orEmpty(),
                fromServer = true,
            )
        } else if (serverId.isNotBlank()) {
            found[serverId] = found.getValue(serverId).copy(fromServer = true)
        }
        rankTrailers(found.values.toList(), title, year)
    }

    private fun oEmbed(videoId: String): Pair<String, String>? {
        val body = getText(
            "https://www.youtube.com/oembed?url=" +
                enc("https://www.youtube.com/watch?v=$videoId") + "&format=json"
        ) ?: return null
        return parseOEmbed(body)
    }

    // ---- Pure parsers / ranking (unit-tested) ----

    internal fun parseOEmbed(body: String): Pair<String, String>? {
        val root = runCatching {
            JsonUtil.json.parseToJsonElement(body) as? JsonObject
        }.getOrNull() ?: return null
        val title = (root["title"] as? JsonPrimitive)?.content.orEmpty()
        val author = (root["author_name"] as? JsonPrimitive)?.content.orEmpty()
        return if (title.isBlank() && author.isBlank()) null else title to author
    }

    internal fun parseInvidious(body: String): List<TrailerCandidate> {
        val array = runCatching {
            JsonUtil.json.parseToJsonElement(body) as? JsonArray
        }.getOrNull() ?: return emptyList()
        return array.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val type = (obj["type"] as? JsonPrimitive)?.content.orEmpty()
            if (type.isNotBlank() && type != "video") return@mapNotNull null
            val id = (obj["videoId"] as? JsonPrimitive)?.content.orEmpty()
            if (!id.matches(videoIdRegex)) return@mapNotNull null
            TrailerCandidate(
                videoId = id,
                title = (obj["title"] as? JsonPrimitive)?.content.orEmpty(),
                channel = (obj["author"] as? JsonPrimitive)?.content.orEmpty(),
                durationSecs = (obj["lengthSeconds"] as? JsonPrimitive)
                    ?.content?.toLongOrNull() ?: 0L,
            )
        }
    }

    private val ytVideoRegex = Regex(
        """"videoId":"([A-Za-z0-9_-]{11})".{0,600}?"title":\{"runs":\[\{"text":"((?:[^"\\]|\\.)*)"""",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val ytChannelRegex = Regex(
        """"ownerText":\{"runs":\[\{"text":"((?:[^"\\]|\\.)*)""""
    )

    internal fun parseYouTubeHtml(html: String): List<TrailerCandidate> {
        val out = LinkedHashMap<String, TrailerCandidate>()
        for (match in ytVideoRegex.findAll(html)) {
            val id = match.groupValues[1]
            if (id in out) continue
            val title = unescapeJson(match.groupValues[2])
            val window = html.substring(
                match.range.first,
                minOf(html.length, match.range.last + 1500),
            )
            val channel = ytChannelRegex.find(window)
                ?.groupValues?.getOrNull(1)?.let { unescapeJson(it) }.orEmpty()
            out[id] = TrailerCandidate(id, title, channel)
            if (out.size >= 20) break
        }
        return out.values.toList()
    }

    private fun unescapeJson(text: String): String = runCatching {
        (JsonUtil.json.parseToJsonElement("\"$text\"") as? JsonPrimitive)?.content
    }.getOrNull() ?: text

    private val rejectPhrases = listOf(
        "scene", "clip", "interview", "featurette", "review", "reaction",
        "fan made", "fanmade", "fan-made", "concept", "behind the scenes",
        "bloopers", "gag reel", "explained", "ending explained", "recap",
        "breakdown", "first look", "sneak peek", "promo", "tv spot",
        "deleted", "audition", "press conference", "red carpet",
    )

    private val studioChannels = listOf(
        "marvel", "warner", "universal", "paramount", "sony", "disney",
        "pixar", "netflix", "apple tv", "amazon", "mgm", "lionsgate",
        "a24", "20th century", "searchlight", "focus features", "neon",
        "hbo", "hulu", "peacock", "bbc", "studio", "pictures", "films",
        "entertainment", "official",
    )
    private val trailerChannels = listOf(
        "rapid trailer", "one media", "kinocheck", "filmselect",
        "trailer", "movieclips", "rotten tomatoes",
    )

    /**
     * Rank candidates for [title]/[year]; scenes/interviews/etc. are
     * rejected, teasers sink below any real trailer. Candidates whose
     * title doesn't mention the film at all are dropped (unless they are
     * the server-provided id with unknown metadata).
     */
    fun rankTrailers(
        candidates: List<TrailerCandidate>,
        title: String,
        year: Int?,
    ): List<TrailerCandidate> {
        val titleTokens = CatalogQuery.titleKey(title)
            .split(' ').filter { it.length > 1 }.toSet()
        fun score(candidate: TrailerCandidate): Double? {
            val text = candidate.title.lowercase()
            val channel = candidate.channel.lowercase()
            if (text.isBlank()) {
                // Unknown metadata: only trust the server-provided id.
                return if (candidate.fromServer) 10.0 else null
            }
            if (rejectPhrases.any { it in text }) return null
            val candidateTokens = CatalogQuery.titleKey(candidate.title)
                .split(' ').toSet()
            val mentioned = titleTokens.count { it in candidateTokens }
            if (titleTokens.isNotEmpty() && mentioned == 0) return null
            var score = 0.0
            if ("official trailer" in text) score += 100.0
            else {
                if ("official" in text) score += 40.0
                if ("trailer" in text) score += 50.0
            }
            if ("teaser" in text) score -= 60.0
            if (titleTokens.isNotEmpty()) {
                score += 30.0 * mentioned / titleTokens.size
            }
            if (year != null && year.toString() in text) score += 10.0
            if (studioChannels.any { it in channel }) score += 40.0
            else if (trailerChannels.any { it in channel }) score += 12.0
            when {
                candidate.durationSecs in 45..240 -> score += 10.0
                candidate.durationSecs in 1..44 -> score -= 15.0
                candidate.durationSecs > 360 -> score -= 20.0
            }
            if (candidate.fromServer) score += 5.0
            return score
        }
        return candidates
            .mapNotNull { candidate -> score(candidate)?.let { candidate to it } }
            .sortedByDescending { it.second }
            .map { it.first }
    }
}

package com.neo.novastream.data

import com.neo.novastream.data.JsonUtil.arr
import com.neo.novastream.data.JsonUtil.bool
import com.neo.novastream.data.JsonUtil.int
import com.neo.novastream.data.JsonUtil.long
import com.neo.novastream.data.JsonUtil.obj
import com.neo.novastream.data.JsonUtil.str
import java.io.File
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * Online subtitle search (v1.2.63) via TheSubtitleDB free JSON API —
 * no account, no API key (verified live 2026-12-13). Provider is kept
 * behind this small surface so another source can be added later
 * without touching the player UI. Results are real API results only;
 * nothing is faked when the provider is unreachable.
 */
object SubtitleSearch {

    data class Result(
        val id: String,
        val language: String,
        val format: String,
        val releaseName: String,
        val hearingImpaired: Boolean,
        val aiGenerated: Boolean,
        val downloadUrl: String,
        val bytes: Long = 0L,
    ) {
        val label: String
            get() = buildString {
                append(language.uppercase())
                append(" · ")
                append(format.uppercase())
                if (hearingImpaired) append(" · CC")
                if (aiGenerated) append(" · AI")
                if (releaseName.isNotBlank()) append(" · ").append(releaseName)
            }
    }

    val LANGUAGES = listOf(
        "ar" to "Arabic", "en" to "English", "fr" to "French",
        "es" to "Spanish", "de" to "German", "tr" to "Turkish",
        "hi" to "Hindi", "ur" to "Urdu",
    )

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    /** Clean a catalog title for provider search (quality tags out). */
    fun cleanTitle(raw: String): String =
        CatalogQuery.titleKey(raw)
            .split(' ')
            .joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
            .ifBlank { raw.trim() }

    fun parseResults(jsonText: String): List<Result> {
        val root = JsonUtil.parseOrNull(jsonText).obj() ?: return emptyList()
        val items = root["subtitles"].obj()?.get("items").arr()
        return items.mapNotNull { element ->
            val item = element.obj() ?: return@mapNotNull null
            val url = item.str("download_url")
            if (url.isBlank()) return@mapNotNull null
            Result(
                id = item.str("id"),
                language = item.str("language").ifBlank { "und" },
                format = item.str("format").ifBlank { "srt" }.lowercase(),
                releaseName = item.str("release_name"),
                hearingImpaired = item.bool("hearing_impaired"),
                aiGenerated = item["ai"] != null &&
                    item.str("ai").isNotBlank() ||
                    item.bool("ai_transcribed"),
                downloadUrl = url,
                bytes = item.long("bytes"),
            )
        }.filter { it.format in setOf("srt", "vtt", "ass", "ssa") }
            .sortedWith(
                compareBy<Result> { it.hearingImpaired }
                    .thenBy { it.aiGenerated }
                    .thenByDescending { it.bytes }
            )
            .take(30)
    }

    /**
     * Search by IMDb id when known (exact), else by title. For series
     * episodes the season/episode path is used with the series IMDb id.
     */
    suspend fun search(
        title: String,
        language: String,
        imdbId: String? = null,
        season: Int? = null,
        episode: Int? = null,
    ): List<Result> = withContext(Dispatchers.IO) {
        val lang = language.ifBlank { "en" }
        val url = when {
            !imdbId.isNullOrBlank() && season != null && episode != null ->
                "https://api.thesubtitledb.org/v1/by-imdb/$imdbId" +
                    "/season/$season/episode/$episode?lang=$lang&limit=30"
            !imdbId.isNullOrBlank() ->
                "https://api.thesubtitledb.org/v1/by-imdb/$imdbId" +
                    "?lang=$lang&limit=30"
            else ->
                "https://api.thesubtitledb.org/v1/by-title?q=" +
                    enc(cleanTitle(title)) + "&lang=$lang&limit=30"
        }
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Streamora (Android IPTV player)")
            .build()
        PlaybackNet.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Subtitle provider HTTP ${response.code}")
            }
            parseResults(response.body?.string().orEmpty())
        }
    }

    /**
     * Download a subtitle into the app cache, applying [delayMs]
     * timestamp shift for SRT/VTT so subtitle delay is real, not a
     * label. Returns the local file to hand to Media3.
     */
    suspend fun download(
        result: Result,
        cacheDir: File,
        delayMs: Long = 0L,
    ): File = withContext(Dispatchers.IO) {
        require(result.downloadUrl.startsWith("https://")) {
            "Subtitle download must be https"
        }
        val request = Request.Builder()
            .url(result.downloadUrl)
            .header("User-Agent", "Streamora (Android IPTV player)")
            .build()
        val bytes = PlaybackNet.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Subtitle download HTTP ${response.code}")
            }
            response.body?.let { body ->
                val bytes = body.bytes()
                require(bytes.size <= 5_000_000) { "Subtitle file too large" }
                bytes
            } ?: throw IllegalStateException("Empty subtitle file")
        }
        val dir = File(cacheDir, "subtitles").apply { mkdirs() }
        val ext = result.format.lowercase()
            .takeIf { it in setOf("srt", "vtt", "ass", "ssa") } ?: "srt"
        val safeId = result.id.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64)
        val file = File(dir, "sub_${safeId}_${delayMs}.$ext")
        if (delayMs != 0L && (ext == "srt" || ext == "vtt")) {
            val text = decodeSubtitle(bytes)
            file.writeText(shiftTimestamps(text, delayMs), Charsets.UTF_8)
        } else {
            file.writeBytes(bytes)
        }
        file
    }

    /** Arabic subtitles often arrive CP1256; decode tolerantly. */
    fun decodeSubtitle(bytes: ByteArray): String {
        val utf8 = String(bytes, Charsets.UTF_8)
        val replacements = utf8.count { it == '\uFFFD' }
        if (replacements == 0) return utf8
        return runCatching {
            String(bytes, charset("windows-1256"))
        }.getOrDefault(utf8)
    }

    private val timeRegex = Regex(
        """(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})"""
    )

    /** Shift every SRT/VTT cue timestamp by [delayMs] (clamped at 0). */
    fun shiftTimestamps(text: String, delayMs: Long): String {
        if (delayMs == 0L) return text
        return timeRegex.replace(text) { match ->
            val (h, m, s, ms) = match.destructured
            val total = h.toLong() * 3_600_000 + m.toLong() * 60_000 +
                s.toLong() * 1_000 + ms.padEnd(3, '0').toLong()
            val shifted = (total + delayMs).coerceAtLeast(0)
            val separator = if (match.value.contains('.')) "." else ","
            "%02d:%02d:%02d%s%03d".format(
                shifted / 3_600_000,
                (shifted / 60_000) % 60,
                (shifted / 1_000) % 60,
                separator,
                shifted % 1_000,
            )
        }
    }
}

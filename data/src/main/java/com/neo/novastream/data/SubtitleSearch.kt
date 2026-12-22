package com.neo.novastream.data

import com.neo.novastream.data.JsonUtil.arr
import com.neo.novastream.data.JsonUtil.bool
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
        /** Which provider/attempt produced this result. */
        val provider: String = "thesubtitledb",
        /** Provider says this subtitle matches the exact file hash. */
        val hashMatch: Boolean = false,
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

    fun parseResults(
        jsonText: String,
        provider: String = "thesubtitledb",
    ): List<Result> {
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
                provider = provider,
                hashMatch = item.bool("hash_match") ||
                    item.bool("movie_hash_match") ||
                    item.str("hash").isNotBlank(),
            )
        }.filter { it.format in setOf("srt", "vtt", "ass", "ssa") }
            .filter { it.downloadUrl.startsWith("https://") }
            .distinctBy {
                it.downloadUrl + "|" + it.language.lowercase()
            }
            .let { rankResults(it) }
            .take(30)
    }

    /**
     * Rank subtitle results for one title (audit F). Exact file
     * hash matches win outright, then release-name agreement with
     * the title/year and — for episodes — the exact SxxExx (a
     * wrong-episode release is pushed below every plausible one),
     * then non-HI, non-AI, larger file. Pure and stable.
     */
    fun rankResults(
        results: List<Result>,
        title: String = "",
        year: Int? = null,
        season: Int? = null,
        episode: Int? = null,
    ): List<Result> {
        val titleTokens = CatalogQuery.titleKey(title)
            .split(' ').filter { it.length >= 3 }.toSet()
        fun score(result: Result): Int {
            var score = 0
            if (result.hashMatch) score += 10_000
            val release = result.releaseName.lowercase()
            val releaseTokens = release
                .split(Regex("[^\\p{L}\\p{N}]+")).toSet()
            score += titleTokens.count { it in releaseTokens } * 10
            if (year != null && year.toString() in releaseTokens) {
                score += 25
            }
            if (season != null && episode != null) {
                val wanted = "s%02de%02d".format(season, episode)
                val anyEpisode = Regex("""s\d{1,2}e\d{1,3}""")
                    .find(release)?.value
                score += when {
                    anyEpisode == wanted -> 500
                    anyEpisode != null -> -500
                    else -> 0
                }
            }
            if (!result.hearingImpaired) score += 5
            if (!result.aiGenerated) score += 5
            return score
        }
        return results.sortedWith(
            compareByDescending<Result> { score(it) }
                .thenByDescending { it.bytes }
        )
    }

    /**
     * OpenSubtitles movie hash of a local file: file size plus
     * the little-endian int64 sums of its first and last 64 KiB,
     * as 16 hex digits. Providers rank an exact-hash subtitle
     * first (see [Result.hashMatch]); this is the value a caller
     * with the actual file (downloaded copy) can match against.
     * Null when the file is too small to hash.
     */
    fun openSubtitlesHash(
        firstChunk: ByteArray,
        lastChunk: ByteArray,
        fileSize: Long,
    ): String? {
        if (fileSize < 65_536L || firstChunk.size < 65_536 ||
            lastChunk.size < 65_536
        ) {
            return null
        }
        var hash = fileSize
        for (chunk in listOf(firstChunk, lastChunk)) {
            var offset = 0
            while (offset + 8 <= 65_536) {
                var value = 0L
                for (i in 7 downTo 0) {
                    value = (value shl 8) or
                        (chunk[offset + i].toLong() and 0xFF)
                }
                hash += value
                offset += 8
            }
        }
        return "%016x".format(hash)
    }

    /** One provider attempt in the fallback chain. */
    data class SearchAttempt(val provider: String, val url: String)

    /**
     * Fallback chain for one search (audit F): exact IMDb id
     * first (episode-scoped for series), then a title search —
     * the old code had a single attempt, so an IMDb id the
     * provider had not indexed (or a provider error on that
     * route) returned nothing even when title results existed.
     */
    fun searchAttempts(
        title: String,
        language: String,
        imdbId: String? = null,
        season: Int? = null,
        episode: Int? = null,
    ): List<SearchAttempt> {
        val lang = language.ifBlank { "ar" }
        val attempts = mutableListOf<SearchAttempt>()
        if (!imdbId.isNullOrBlank() && imdbId.startsWith("tt")) {
            val url = if (season != null && episode != null) {
                "https://api.thesubtitledb.org/v1/by-imdb/$imdbId" +
                    "/season/$season/episode/$episode?lang=$lang&limit=30"
            } else {
                "https://api.thesubtitledb.org/v1/by-imdb/$imdbId" +
                    "?lang=$lang&limit=30"
            }
            attempts += SearchAttempt("thesubtitledb-imdb", url)
        }
        if (title.isNotBlank()) {
            attempts += SearchAttempt(
                "thesubtitledb-title",
                "https://api.thesubtitledb.org/v1/by-title?q=" +
                    enc(cleanTitle(title)) + "&lang=$lang&limit=30",
            )
        }
        return attempts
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
        val attempts = searchAttempts(
            title, language, imdbId, season, episode,
        )
        var lastFailure: Throwable? = null
        val merged = mutableListOf<Result>()
        for ((index, attempt) in attempts.withIndex()) {
            val request = Request.Builder()
                .url(attempt.url)
                .header("User-Agent", "Streamora (Android IPTV player)")
                .build()
            val results = runCatching {
                PlaybackNet.client.newCall(request).execute()
                    .use { response ->
                        if (!response.isSuccessful) {
                            throw IllegalStateException(
                                "Subtitle provider HTTP ${response.code}"
                            )
                        }
                        parseResults(
                            BoundedBody.readString(
                                response.body,
                                BoundedBody.METADATA_BYTES,
                            ).orEmpty(),
                            provider = attempt.provider,
                        )
                    }
            }.getOrElse { failure ->
                // A failed exact attempt falls through to the
                // title attempt instead of surfacing nothing.
                lastFailure = failure
                emptyList()
            }
            merged += results
            // Exact-id hits are authoritative; fall through to
            // the title attempt only when they produced nothing,
            // or nothing for the requested episode.
            val episodeCovered = season == null || episode == null ||
                merged.any {
                    it.hashMatch || it.releaseName.contains(
                        "s%02de%02d".format(season, episode),
                        ignoreCase = true,
                    )
                }
            if (merged.isNotEmpty() && episodeCovered &&
                index == 0 && attempts.size > 1
            ) {
                break
            }
        }
        if (merged.isEmpty()) {
            lastFailure?.let { throw it }
            return@withContext emptyList()
        }
        val year = Regex("""(19|20)\d{2}""").find(title)
            ?.value?.toIntOrNull()
        rankResults(
            merged.distinctBy {
                it.downloadUrl + "|" + it.language.lowercase()
            },
            title = title,
            year = year,
            season = season,
            episode = episode,
        ).take(30)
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

    /**
     * Convert any supported subtitle payload to UTF-8 SRT text
     * (Batch B DLNA sidecar: Samsung CaptionInfoEx wants SRT).
     * Arabic CP1256 is decoded first, VTT/ASS are rewritten cue by
     * cue, styling tags are stripped, and [delayMs] is applied.
     * Returns "" when no cues survive — the caller then casts
     * without a sidecar instead of sending the TV a broken file.
     */
    fun toSrt(bytes: ByteArray, format: String, delayMs: Long = 0L): String {
        val text = decodeSubtitle(bytes)
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
        val srt = when (format.lowercase()) {
            "vtt" -> vttToSrt(text)
            "ass", "ssa" -> assToSrt(text)
            else -> text.trim()
        }
        if (!srt.contains("-->")) return ""
        val shifted = if (delayMs != 0L) {
            shiftTimestamps(srt, delayMs)
        } else {
            srt
        }
        return shifted.trim() + "\n"
    }

    /** True for an Arabic subtitle by language code or script. */
    fun isArabic(language: String, text: String = ""): Boolean {
        val lang = language.trim().lowercase()
            .substringBefore('-').substringBefore('_')
        if (lang == "ar" || lang == "ara") return true
        if (text.isBlank()) return false
        var arabic = 0
        var letters = 0
        for (ch in text) {
            if (ch.isLetter()) {
                letters++
                if (ch.code in 0x0600..0x06FF ||
                    ch.code in 0x0750..0x077F ||
                    ch.code in 0x08A0..0x08FF
                ) {
                    arabic++
                }
            }
        }
        return letters > 0 && arabic * 2 >= letters
    }

    private fun vttToSrt(text: String): String {
        val out = StringBuilder()
        var cue = 0
        val blocks = text.split(Regex("""\n\s*\n"""))
        for (block in blocks) {
            val lines = block.lines().map { it.trim() }
                .filter { it.isNotBlank() }
            val timingIndex = lines.indexOfFirst { "-->" in it }
            if (timingIndex < 0) continue
            val timing = lines[timingIndex]
                .substringBefore(" align:")
                .substringBefore(" position:")
                .replace('.', ',')
            val body = lines.drop(timingIndex + 1)
                .joinToString("\n") { stripSubtitleTags(it) }
                .trim()
            if (body.isBlank()) continue
            cue++
            out.append(cue).append('\n')
                .append(timing.trim()).append('\n')
                .append(body).append("\n\n")
        }
        return out.toString().trim()
    }

    private fun assToSrt(text: String): String {
        data class Cue(val startMs: Long, val endMs: Long, val body: String)
        val cues = mutableListOf<Cue>()
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (!line.startsWith("Dialogue:", ignoreCase = true)) continue
            // Dialogue: Layer,Start,End,Style,Name,MarginL,MarginR,
            // MarginV,Effect,Text (Text may contain commas).
            val parts = line.substringAfter(':').split(',', limit = 10)
            if (parts.size < 10) continue
            val start = parseAssTime(parts[1]) ?: continue
            val end = parseAssTime(parts[2]) ?: continue
            val body = parts[9]
                .replace(Regex("""\{[^}]*\}"""), "")
                .replace("\\N", "\n")
                .replace("\\n", "\n")
                .replace("\\h", " ")
                .let { stripSubtitleTags(it) }
                .trim()
            if (body.isBlank() || end <= start) continue
            cues.add(Cue(start, end, body))
        }
        return cues.sortedBy { it.startMs }
            .mapIndexed { index, cue ->
                "${index + 1}\n" +
                    "${formatSrtTime(cue.startMs)} --> " +
                    "${formatSrtTime(cue.endMs)}\n${cue.body}"
            }
            .joinToString("\n\n")
    }

    private fun parseAssTime(value: String): Long? {
        val match = Regex("""(\d+):(\d{2}):(\d{2})\.(\d{1,2})""")
            .matchEntire(value.trim()) ?: return null
        val (h, m, sec, centis) = match.destructured
        return h.toLong() * 3_600_000L + m.toLong() * 60_000L +
            sec.toLong() * 1_000L + centis.padEnd(2, '0').toLong() * 10L
    }

    private fun formatSrtTime(ms: Long): String {
        val total = ms.coerceAtLeast(0L)
        return "%02d:%02d:%02d,%03d".format(
            total / 3_600_000L,
            (total / 60_000L) % 60L,
            (total / 1_000L) % 60L,
            total % 1_000L,
        )
    }

    private fun stripSubtitleTags(text: String): String = text
        .replace(Regex("<[^>]+>"), "")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .trim()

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

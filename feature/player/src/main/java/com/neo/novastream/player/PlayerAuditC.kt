package com.neo.novastream.player

import com.neo.novastream.data.PlaybackTuning
import com.neo.novastream.data.SubtitleSearch

/**
 * Audit C player policies (pure + unit-tested): adaptive Auto
 * cap under Data saver, live-drawer preconnect targets,
 * subtitle provider fallback/ranking, scrub-thumbnail policy.
 * No automatic quality/version picking anywhere here: the cap
 * only bounds the adaptive (Auto) ladder on metered data, a
 * manual quality override remains the user's choice.
 */
object PlayerAuditC {

    /** Data-saver adaptive ceiling: ~480p-class bitrate. */
    const val DATA_SAVER_MAX_BITRATE: Int = 1_500_000

    /**
     * Max adaptive video bitrate, or [Int.MAX_VALUE] for no
     * cap. Mirrors NetworkGate semantics: Data saver only
     * bites on a connected metered network, so Wi-Fi playback
     * is never silently degraded.
     */
    fun adaptiveCapBitrate(
        dataSaver: Boolean,
        connected: Boolean,
        metered: Boolean,
    ): Int = if (dataSaver && connected && metered) {
        DATA_SAVER_MAX_BITRATE
    } else {
        Int.MAX_VALUE
    }

    /**
     * Origins worth preconnecting when the live drawer opens:
     * the backup server first (zap/failover target), then
     * distinct M3U channel origins, capped. Preconnect is
     * DNS/TCP/TLS only (PlaybackNet HEAD "/") — never a stream
     * fetch, so the max-1 slot and the current channel are
     * untouched. The current origin is already connected and
     * excluded. Credential paths never leave the device:
     * origins carry no path/query.
     */
    fun drawerPreconnectOrigins(
        currentUrl: String,
        fallbackUrl: String,
        channelUrls: List<String>,
        cap: Int = 4,
    ): List<String> {
        val current = PlaybackTuning.originOf(currentUrl)
        val origins = LinkedHashSet<String>()
        // Exclude the current origin BEFORE the cap: removing
        // it after filling to cap wasted a preconnect slot
        // (and a fallback on the current origin must not
        // re-add it).
        fun add(url: String) {
            val origin = PlaybackTuning.originOf(url) ?: return
            if (origin != current) origins += origin
        }
        add(fallbackUrl)
        for (url in channelUrls) {
            if (origins.size >= cap) break
            add(url)
        }
        return origins.take(cap)
    }

    private val qualityTokens = listOf(
        "2160p", "1080p", "720p", "480p", "4k",
    )
    private val sourceTokens = listOf(
        "web-dl", "webrip", "bluray", "blu-ray", "hdtv", "hdrip",
    )

    /**
     * Rank subtitle results for THIS stream: exact episode
     * token wins, a wrong-episode release is buried, quality/
     * source tokens matching the stream hint help, hearing-
     * impaired/AI and ASS (styling stripped in overlay) rank
     * below plain SRT/VTT. Duplicates (same download URL, or
     * same release+language+format — the provider's hash-less
     * duplicates) collapse to the first occurrence. A true
     * file-hash match is impossible here: hashing needs the
     * video bytes, and fetching them would spend the max-1
     * connection.
     */
    fun rankSubtitles(
        results: List<SubtitleSearch.Result>,
        season: Int?,
        episode: Int?,
        streamHint: String,
    ): List<SubtitleSearch.Result> {
        val hint = streamHint.lowercase()
        val seen = HashSet<String>()
        val deduped = results.filter { result ->
            val key = result.downloadUrl.ifBlank {
                result.releaseName.lowercase() + "|" +
                    result.language + "|" + result.format
            }
            seen.add(key)
        }
        fun score(result: SubtitleSearch.Result): Int {
            val release = result.releaseName.lowercase()
            var value = 0
            // Provider-verified exact file-hash match beats
            // every heuristic below.
            if (result.hashMatch) value += 100
            if (season != null && episode != null) {
                val exact = "s" +
                    season.toString().padStart(2, '0') + "e" +
                    episode.toString().padStart(2, '0')
                val anyEpisode = Regex("s\\d{1,2}e\\d{1,3}")
                value += when {
                    exact in release -> 40
                    anyEpisode.containsMatchIn(release) -> -40
                    else -> 0
                }
            }
            for (token in qualityTokens) {
                if (token in release && token in hint) value += 15
            }
            for (token in sourceTokens) {
                if (token in release && token in hint) value += 10
            }
            value += when (result.format.lowercase()) {
                "srt" -> 10
                "vtt" -> 8
                "ass", "ssa" -> 4
                else -> 0
            }
            if (result.hearingImpaired) value -= 30
            if (result.aiGenerated) value -= 20
            if (result.bytes in 10_000L..2_000_000L) value += 5
            return value
        }
        return deduped.sortedByDescending { score(it) }
    }

    enum class SubtitleDelayRoute {
        /** Embedded track (incl. ASS/PGS bitmap cues) shifted
         *  by DelayedTextRenderer. */
        EMBEDDED_RENDERER,

        /** External file cues shifted at overlay lookup. */
        OVERLAY,

        /** No delay path (external PGS bitmap file). */
        NONE,
    }

    /**
     * Where subtitle delay applies. Embedded ASS and PGS both
     * reach the text renderer as timed cues, so the delay
     * renderer shifts them; external ASS/SRT/VTT shift at
     * overlay cue lookup; an external PGS file has no cue
     * text to shift and is not a supported external format.
     */
    fun subtitleDelayRoute(
        external: Boolean,
        format: String,
    ): SubtitleDelayRoute {
        val clean = format.lowercase().trim()
            .removePrefix(".")
        return when {
            !external -> SubtitleDelayRoute.EMBEDDED_RENDERER
            clean in setOf("srt", "vtt", "ass", "ssa") ->
                SubtitleDelayRoute.OVERLAY
            else -> SubtitleDelayRoute.NONE
        }
    }

    /**
     * Scrub-thumbnail policy. Remote streams are NEVER
     * thumbnailed by extraction: a second connection for
     * frames would spend the max-1 slot (and hand the
     * credential URL to a retriever). Only local downloads
     * may be extracted, in bounded time buckets so a long
     * movie cannot cache unbounded bitmaps.
     */
    fun scrubThumbnailsAllowed(url: String): Boolean =
        url.startsWith("file:") || url.startsWith("content:")

    /** Bucket start for [positionMs]; bucket size grows so
     *  at most ~240 thumbnails span the title. */
    fun scrubThumbnailBucketMs(
        positionMs: Long,
        durationMs: Long,
    ): Long {
        if (durationMs <= 0L) return 0L
        val bucketSize = maxOf(5_000L, durationMs / 240L)
        return (positionMs.coerceIn(0L, durationMs) /
            bucketSize) * bucketSize
    }
}

package com.neo.novastream.player

import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.text.TextRenderer
import com.neo.novastream.data.StreamFormat
import java.net.URI
import java.security.MessageDigest

/**
 * Batch A playback resilience: bounded auto-recovery, per-channel
 * live-format memory, real error text, track labels and stats
 * formatting.
 *
 * Everything here is pure (no Android/Compose state) so it is
 * unit-tested directly. The player screen owns the side effects
 * (reloading media items, prefs writes, hints). Default playback
 * is untouched: recovery only runs after a stall/error, and the
 * subtitle-delay renderer only exists while a non-zero delay is set.
 */
object PlaybackRecovery {

    enum class Action {
        RETRY_SAME, FLIP_FORMAT, TRY_ALTERNATE, TRY_BACKUP, GIVE_UP,
    }

    /** Decoder-family errors (audit playback batch). */
    val decoderErrorCodes: Set<Int> = setOf(
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    )

    fun isDecoderError(errorCode: Int): Boolean =
        errorCode in decoderErrorCodes

    /**
     * Delay gate: only renderer-family failures (decoder 4xxx,
     * audio-track 5xxx) may drop the user's audio/subtitle delay
     * and rebuild stock. Network (2xxx), parsing (3xxx), DRM and
     * live-window errors are not caused by the delay chain, so
     * they go through bounded recovery WITH the delay kept —
     * previously any error silently discarded the delay.
     */
    fun shouldDropDelayForError(errorCode: Int): Boolean =
        errorCode in 4000..5999

    /** Live latency targets per buffer profile (HLS/DASH only).
     *  Conservative: never below the profile's rebuffer need. */
    data class LiveLatency(
        val targetOffsetMs: Long,
        val minOffsetMs: Long,
        val maxOffsetMs: Long,
    )

    fun liveLatency(profileName: String): LiveLatency = when (profileName) {
        "LOW" -> LiveLatency(8_000L, 4_000L, 20_000L)
        "HIGH" -> LiveLatency(20_000L, 10_000L, 45_000L)
        else -> LiveLatency(12_000L, 6_000L, 30_000L)
    }

    /** LiveConfiguration only helps adaptive live (HLS/DASH);
     *  progressive TS/MKV live keeps stock behaviour. */
    fun shouldApplyLiveLatency(isLive: Boolean, mimeType: String?): Boolean =
        isLive && mimeType in setOf(
            "application/x-mpegURL", "application/dash+xml",
        )

    /**
     * Ordered, bounded recovery steps for one incident. At most
     * four automatic attempts, then the real error is shown —
     * never an endless retry loop burning the single connection.
     *
     * Live with backup: retry → flip HLS/TS → backup server
     * (same format as the flipped attempt) → flip back on backup.
     * VOD/series with no alternate copy: retry → retry → backup
     * (or a third retry with no backup). The extra VOD retry
     * matters on max-1 accounts: the first reload can still
     * collide with the server holding the previous connection,
     * and giving up after that one collision was Mohammed's
     * exact stall screen. Local files share the same bounded
     * steps; their reloads are cheap and cannot loop forever.
     *
     * VOD/series WITH alternate copies (another version of the
     * same title, or the same stream id in another container):
     * one slot-freeing retry of the chosen copy for a transient
     * failure, then each alternate once, then the backup
     * server. Retrying a copy that already failed two more
     * times before touching a working version was the
     * "stream failed — retrying while other titles play" loop:
     * the chosen copy is broken, its siblings are not.
     * [skipRetrySame] drops even that first retry when the
     * failure proves THIS copy is the problem (see
     * [isDefinitiveCopyError]) or the first load stalled before
     * ever playing — the backoff before the alternate still
     * gives the max-1 slot time to free.
     */
    fun steps(
        canFlipFormat: Boolean,
        hasBackup: Boolean,
        alternateCount: Int = 0,
        skipRetrySame: Boolean = false,
    ): List<Action> = when {
        canFlipFormat -> buildList {
            add(Action.RETRY_SAME)
            add(Action.FLIP_FORMAT)
            if (hasBackup) {
                add(Action.TRY_BACKUP)
                add(Action.FLIP_FORMAT)
            }
        }
        alternateCount > 0 -> buildList {
            if (!skipRetrySame) add(Action.RETRY_SAME)
            repeat(alternateCount.coerceAtMost(MAX_ALTERNATE_TARGETS)) {
                add(Action.TRY_ALTERNATE)
            }
            if (hasBackup) add(Action.TRY_BACKUP)
        }
        skipRetrySame -> buildList {
            // This copy definitively failed and there is no
            // alternate: only a different server can differ.
            // Retrying the same URL would just loop the error.
            if (hasBackup) add(Action.TRY_BACKUP)
        }
        else -> buildList {
            add(Action.RETRY_SAME)
            add(Action.RETRY_SAME)
            if (hasBackup) {
                add(Action.TRY_BACKUP)
            } else {
                add(Action.RETRY_SAME)
            }
        }
    }

    /** Step for [attempt] (0-based count of attempts already made). */
    fun nextAction(
        attempt: Int,
        canFlipFormat: Boolean,
        hasBackup: Boolean,
        alternateCount: Int = 0,
        skipRetrySame: Boolean = false,
    ): Action = steps(
        canFlipFormat, hasBackup, alternateCount, skipRetrySame,
    ).getOrElse(attempt) { Action.GIVE_UP }

    fun maxAttempts(
        canFlipFormat: Boolean,
        hasBackup: Boolean,
        alternateCount: Int = 0,
        skipRetrySame: Boolean = false,
    ): Int = steps(
        canFlipFormat, hasBackup, alternateCount, skipRetrySame,
    ).size

    /** Alternate copies tried per incident, at most. */
    const val MAX_ALTERNATE_TARGETS = 4

    /**
     * Failures that prove THIS copy/container is the problem,
     * so retrying the identical URL cannot help: the server
     * says the stream does not exist, or the container/codec
     * format itself is unsupported. Network, timeout, 403
     * (connection limit) and generic decoder failures are NOT
     * definitive — they can be transient or device-side, and
     * keep the slot-freeing retry of the chosen copy.
     */
    fun isDefinitiveCopyError(
        errorCode: Int,
        httpStatus: Int? = null,
    ): Boolean =
        httpStatus == 404 ||
            errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ||
            errorCode ==
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
            errorCode ==
                PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED ||
            errorCode ==
                PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
            errorCode == PlaybackException
                .ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES

    /**
     * The same Xtream movie/episode stream id in another
     * container extension. Panels sometimes catalog a title
     * with the wrong container_extension (or the file was
     * replaced), so the catalogued .mkv 404s / will not parse
     * while the same id as .mp4 plays. Only /movie/ and
     * /series/ paths swap — live has its own HLS/TS flip, and
     * direct/local URLs are never rewritten. Query preserved.
     * At most two swaps, most-likely container first.
     */
    fun containerSwaps(url: String): List<String> {
        if (isLocalUrl(url)) return emptyList()
        val path = url.substringBefore('?').substringBefore('#')
        if (!path.contains("/movie/") && !path.contains("/series/")) {
            return emptyList()
        }
        val suffix = url.substring(path.length)
        val ext = path.substringAfterLast('.', "")
            .lowercase()
            .takeIf { it.length in 2..5 && it.all(Char::isLetterOrDigit) }
            ?: ""
        val candidates = when (ext) {
            "mkv" -> listOf("mp4", "ts")
            "mp4", "m4v", "mov" -> listOf("mkv", "ts")
            "avi", "wmv", "flv" -> listOf("mp4", "mkv")
            "ts" -> listOf("mp4", "mkv")
            // No/unknown extension: appending the two common
            // containers is the only rewrite available.
            else -> listOf("mkv", "mp4")
        }
        val base = if (ext.isEmpty()) path else path.dropLast(ext.length + 1)
        return candidates.map { "$base.$it$suffix" }
            .filter { it != url }
    }

    /**
     * Ordered alternate targets for one title: other versions
     * of the same title first (already quality-ranked by the
     * catalog: FHD before HD before 4K), with the chosen
     * copy's container swap right after the first version —
     * if every version shares the broken container, the swap
     * is reached early; if the chosen copy is simply dead,
     * the next version is reached first. The primary and
     * backup-server URLs are never repeated as alternates,
     * duplicates drop, and the list is capped so recovery
     * stays bounded. URLs are used as-is and never logged.
     */
    fun alternateTargets(
        primaryUrl: String,
        fallbackUrl: String,
        alternateUrls: List<String>,
    ): List<String> {
        val versions = alternateUrls
            .filter { it.isNotBlank() && it != primaryUrl && it != fallbackUrl }
            .distinct()
        val swaps = containerSwaps(primaryUrl)
            .filter { it != fallbackUrl && it !in versions }
        val ordered = buildList {
            versions.firstOrNull()?.let { add(it) }
            swaps.firstOrNull()?.let { add(it) }
            addAll(versions.drop(1))
            addAll(swaps.drop(1))
        }
        return ordered.distinct().take(MAX_ALTERNATE_TARGETS)
    }

    /**
     * Backoff before attempt [attempt] (0-based): 2.5s, 5s,
     * 8s, 8s. The player is STOPPED before this wait (see
     * PlayerScreen.attemptRecovery), so the wait is time for
     * the server to release the max-1 slot held by the dying
     * connection. The old 1s wait ran while the old loader
     * was still connected, so the retry fought it.
     */
    fun backoffMs(attempt: Int): Long = when (attempt) {
        0 -> 2_500L
        1 -> 5_000L
        else -> 8_000L
    }

    /**
     * How long continuous buffering counts as a stall. The first
     * load gets longest (slow Xtream starts are normal); a
     * mid-playback stall after the title already played is
     * declared sooner. Later recovery attempts get less patience
     * so a dead stream reaches the real error in bounded time.
     */
    fun stallThresholdMs(attempt: Int, hasPlayed: Boolean): Long = when {
        // Recovery reloads get MORE patience, not less: they
        // start while the server may still be freeing the
        // max-1 slot, and 12s declared Mohammed's stream dead
        // while it was still legitimately reconnecting.
        attempt > 0 -> 25_000L
        hasPlayed -> 20_000L
        // First load: 30s of NO progress. The old 15s tore down
        // slow-but-working Xtream starts (MKV cue seek, server
        // spin-up, max-1 slot freeing), discarded every buffered
        // byte and restarted on a fresh connection — perceived
        // as much longer loading/more buffering since v1.2.138.
        else -> 30_000L
    }

    /**
     * Progress-aware stall declaration: buffering with bytes
     * still arriving (buffered position advancing) is slow
     * loading, not a stall, and must never be reloaded. Only
     * [thresholdMs] with no progress declares a stall, with an
     * absolute [capMs] so a trickle that never becomes playable
     * still reaches bounded recovery/error.
     */
    fun stallDeclared(
        msSinceProgress: Long,
        thresholdMs: Long,
        totalBufferingMs: Long,
        capMs: Long,
    ): Boolean =
        msSinceProgress >= thresholdMs || totalBufferingMs >= capMs

    /** Absolute cap for one buffering episode before recovery. */
    fun stallCapMs(attempt: Int, hasPlayed: Boolean): Long = when {
        attempt > 0 -> 90_000L
        hasPlayed -> 90_000L
        else -> 120_000L
    }

    /**
     * Did this buffering sample make progress versus the
     * PREVIOUS sample? Comparing against the maximum ever
     * seen (the old watchdog) broke after every seek/reload:
     * bufferedPosition resets below the old maximum, so bytes
     * arriving again counted as "no progress" until they
     * passed the pre-seek peak — a seek a few seconds forward
     * after applying subtitles therefore declared a stall on
     * a stream that was loading fine. A drop in buffered or
     * position is a seek/reload reset and also counts as
     * activity (the caller re-baselines and restarts its
     * stall clock). Any forward movement counts: a 4K stream
     * on a slow server can advance buffered media by far less
     * than the old 250ms-per-second bar while still loading.
     */
    fun bufferingProgress(
        previousBufferedMs: Long,
        bufferedMs: Long,
        previousPositionMs: Long,
        positionMs: Long,
    ): Boolean =
        // A decrease is a sliding live window / reset, not new
        // playable data; counting it delayed stall recovery.
        bufferedMs > previousBufferedMs ||
            positionMs > previousPositionMs + 50L

    enum class EndedDecision { RECOVER, COMPLETE }

    /** Live EOF and truncated VOD are failures, not completion. */
    fun endedDecision(
        isLive: Boolean,
        isCatchup: Boolean,
        positionMs: Long,
        durationMs: Long,
    ): EndedDecision = when {
        isLive && !isCatchup -> EndedDecision.RECOVER
        durationMs > 0L && positionMs < durationMs - 20_000L ->
            EndedDecision.RECOVER
        // Audit2 #19: unknown duration ending in the first
        // minute is a truncated stream, not a finished title.
        durationMs <= 0L && positionMs < 60_000L ->
            EndedDecision.RECOVER
        else -> EndedDecision.COMPLETE
    }

    /**
     * Keyframe tolerance for a user seek. Inside the buffer
     * the seek is exact and instant. Outside it, exact-frame
     * hunting over a fresh range request is the slow path:
     * a few seconds of tolerance lets the extractor land on
     * the nearby sync sample. Longer jumps (minutes) get a
     * little more tolerance, where a few seconds either way
     * is invisible but a stall is not.
     */
    /**
     * Resume/recovery tolerance: exact inside the buffer
     * (instant anyway); outside it a 750ms sync-point window
     * lands on the nearby keyframe instead of exact-frame
     * hunting through a whole GOP over a fresh range request
     * (v1.2.197 made every resume truly exact and play felt
     * slow). Landing stays within 0.75s of the promise.
     * Watch Together / Skip Intro pass 0 and stay exact.
     */
    fun preciseSeekToleranceMs(
        requestedMs: Long,
        inBuffer: Boolean,
    ): Long = if (inBuffer) 0L else requestedMs

    fun seekToleranceMs(distanceMs: Long, inBuffer: Boolean): Long =
        when {
            inBuffer -> 0L
            distanceMs <= 15_000L -> 2_000L
            distanceMs <= 60_000L -> 3_000L
            else -> 5_000L
        }

    /**
     * Resume point for a recovery reload (Phase 6). A pending
     * coalesced seek is the user's intended position even
     * before it flushes. Once the title has played, position
     * 0 is real — the user seeked back to the start — and
     * must never fall back to the stale request resume point
     * (seek to zero, error, recovery jumped back to the old
     * resume spot). The request resume point only applies
     * when playback never started, i.e. the first load failed
     * before its resume seek could land.
     */
    fun recoveryResumeMs(
        currentPositionMs: Long,
        pendingSeekTargetMs: Long,
        hasPlayed: Boolean,
        requestResumeMs: Long,
    ): Long = when {
        pendingSeekTargetMs >= 0L -> pendingSeekTargetMs
        currentPositionMs > 0L -> currentPositionMs
        hasPlayed -> 0L
        else -> requestResumeMs.coerceAtLeast(0L)
    }

    fun isLocalUrl(url: String): Boolean =
        url.startsWith("file:") || url.startsWith("content:")

    /** Live format of an Xtream live URL, or null when not flippable. */
    fun liveFormatOf(url: String): StreamFormat? {
        val path = url.substringBefore('?').substringBefore('#')
        return when {
            path.endsWith(".m3u8", ignoreCase = true) -> StreamFormat.HLS
            path.endsWith(".ts", ignoreCase = true) -> StreamFormat.TS
            else -> null
        }
    }

    /**
     * The same live URL in the other format (HLS <-> TS), query
     * preserved. Null for anything that is not an Xtream-style
     * live URL — VOD/episode/catch-up/direct URLs never flip.
     */
    fun flipLiveFormat(url: String): String? {
        if (isLocalUrl(url)) return null
        val format = liveFormatOf(url) ?: return null
        // Only /live/ paths flip: a movie ending in .ts is a file,
        // not a live format choice.
        val path = url.substringBefore('?').substringBefore('#')
        if (!path.contains("/live/")) return null
        val flippedExt = if (format == StreamFormat.HLS) ".ts" else ".m3u8"
        val extLength = if (format == StreamFormat.HLS) 5 else 3
        return path.dropLast(extLength) + flippedExt +
            url.substring(path.length)
    }

    /** [url] rewritten to [format] when it is a flippable live URL. */
    fun withLiveFormat(url: String, format: StreamFormat): String =
        if (liveFormatOf(url) == format) url
        else flipLiveFormat(url) ?: url

    fun hostOf(url: String): String =
        runCatching { URI(url).host.orEmpty() }.getOrDefault("")

    /**
     * Other-server URL for the backup step: whichever of
     * primary/fallback is not currently playing, rewritten to the
     * format currently in use (a format that just failed on the
     * primary is not retried blindly on the backup). Null when
     * there is no distinct other server.
     */
    fun backupTarget(
        activeUrl: String,
        primaryUrl: String,
        fallbackUrl: String,
    ): String? {
        val activeHost = hostOf(activeUrl)
        val other = listOf(primaryUrl, fallbackUrl).firstOrNull {
            it.isNotBlank() && hostOf(it).isNotBlank() &&
                !hostOf(it).equals(activeHost, ignoreCase = true)
        } ?: return null
        val format = liveFormatOf(activeUrl) ?: return other
        return withLiveFormat(other, format)
    }

    // ---- Per-channel format memory (bounded LRU, one prefs string) ----

    const val MAX_REMEMBERED_CHANNELS = 100

    /**
     * Opaque per-channel key: hash of server host + channel id.
     * No credentials, no raw host in prefs. Channel ids differ
     * per server, so the host must be part of the key.
     */
    fun channelKey(url: String, itemId: String): String {
        if (itemId.isBlank()) return ""
        val host = hostOf(url)
        if (host.isBlank()) return ""
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$host|$itemId".toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    /** Decode "key=HLS;key=TS" (oldest first). Malformed entries drop. */
    fun decodeFormatMemory(raw: String): List<Pair<String, StreamFormat>> =
        raw.split(';').mapNotNull { entry ->
            val key = entry.substringBefore('=', "")
            val format = runCatching {
                StreamFormat.valueOf(entry.substringAfter('=', ""))
            }.getOrNull()
            if (key.isBlank() || format == null) null else key to format
        }

    fun rememberedFormat(raw: String, key: String): StreamFormat? =
        if (key.isBlank()) null
        else decodeFormatMemory(raw).lastOrNull { it.first == key }?.second

    /**
     * New memory string with [key] -> [format] as most-recent,
     * capped at [MAX_REMEMBERED_CHANNELS] (oldest evicted).
     * A null [format] removes the entry (channel plays fine on
     * the global setting again, so nothing needs remembering).
     */
    fun updateFormatMemory(
        raw: String,
        key: String,
        format: StreamFormat?,
    ): String {
        if (key.isBlank()) return raw
        val entries = decodeFormatMemory(raw)
            .filter { it.first != key }
            .toMutableList()
        if (format != null) entries += key to format
        return entries.takeLast(MAX_REMEMBERED_CHANNELS)
            .joinToString(";") { "${it.first}=${it.second.name}" }
    }

    // ---- Real error text (never credentials) ----

    /**
     * Strip anything that could carry credentials out of an error
     * message: whole URLs (Xtream URLs embed username/password),
     * and user:pass@ authorities.
     */
    fun sanitizeErrorDetail(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw
            .replace(Regex("""https?://\S+"""), "[stream URL]")
            .replace(Regex("""\S+:\S+@"""), "[credentials]@")
            .trim()
            .take(180)
    }

    /**
     * Honest, specific playback error: what actually failed
     * (HTTP status, DNS, timeout, decoder, container...) instead
     * of one generic "stream may be offline" for everything.
     * [httpStatus] is extracted by the caller from the cause
     * chain; [causeName]/[causeMessage] are sanitized here.
     */
    fun describeError(
        errorCode: Int,
        httpStatus: Int? = null,
        causeName: String = "",
        causeMessage: String? = null,
        isLocal: Boolean = false,
        attemptsMade: Int = 0,
    ): String {
        if (isLocal) {
            return "This downloaded file couldn't be played. " +
                "It may be incomplete — delete it and download again."
        }
        val headline = when {
            httpStatus == 401 || httpStatus == 403 ->
                "The server refused this stream (HTTP $httpStatus). " +
                    "Your account may have reached its connection " +
                    "limit, or the login expired — close other " +
                    "streams/devices, then Retry."
            httpStatus == 404 ->
                "The server says this stream doesn't exist " +
                    "(HTTP 404). It may have been removed or moved."
            httpStatus == 429 ->
                "The server is rate-limiting this account " +
                    "(HTTP 429). Wait a moment, then Retry."
            httpStatus != null && httpStatus >= 500 ->
                "The server failed while serving this stream " +
                    "(HTTP $httpStatus). Try again shortly."
            httpStatus != null ->
                "The server answered HTTP $httpStatus for this stream."
            causeName.contains("UnknownHost") ->
                "Couldn't reach the server — its address didn't " +
                    "resolve. Check your connection/DNS, then Retry."
            causeName.contains("SocketTimeout") ||
                causeName.contains("Timeout") ->
                "The server took too long to respond. " +
                    "Check your connection, then Retry."
            causeName.contains("SSL") || causeName.contains("Certificate") ->
                "Secure connection to the server failed " +
                    "(certificate problem on the server side)."
            errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ->
                "This device's decoder can't play this stream's " +
                    "video/audio codec."
            errorCode ==
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                errorCode ==
                PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED ->
                "This stream's container/format isn't supported " +
                    "by the player."
            errorCode ==
                PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW ->
                "This live stream fell too far behind the live " +
                    "edge. Retry to rejoin live."
            errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                errorCode ==
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                "Network connection to the server failed. " +
                    "Check your connection, then Retry."
            errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                "The server refused this stream (bad HTTP status). " +
                    "Your account may have reached its connection limit."
            errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
                "The server says this stream doesn't exist."
            else ->
                "Playback failed. The stream may be offline, or " +
                    "your account may have reached its connection " +
                    "limit (close other streams/devices, then Retry)."
        }
        val detail = sanitizeErrorDetail(causeMessage)
        val tried = if (attemptsMade > 0) {
            " Automatic recovery tried $attemptsMade " +
                if (attemptsMade == 1) "fix." else "fixes."
        } else {
            ""
        }
        return headline + tried +
            if (detail.isNotBlank() && !headline.contains(detail)) {
                "\nDetail: $detail"
            } else {
                ""
            }
    }

    fun stallError(attemptsMade: Int, waitedMs: Long): String =
        "This stream stalled — no playable data for " +
            "${waitedMs / 1000}s" +
            if (attemptsMade > 0) {
                " after $attemptsMade automatic " +
                    if (attemptsMade == 1) "fix." else "fixes."
            } else {
                "."
            } +
            " The server may be overloaded, or your account may " +
            "have reached its connection limit."

    // ---- Max-1 connection hazards (download / external player) ----

    enum class Handoff { STOP_LOCAL_FIRST, PROCEED, BLOCK_CASTING }

    /**
     * Downloading or handing the stream to another app while
     * local playback holds the account's single connection makes
     * both fail. Local files hold no connection; a live cast
     * owns the connection and must not be silently killed.
     */
    fun handoffDecision(url: String, castOwnsPlayback: Boolean): Handoff =
        when {
            castOwnsPlayback && !isLocalUrl(url) -> Handoff.BLOCK_CASTING
            isLocalUrl(url) -> Handoff.PROCEED
            else -> Handoff.STOP_LOCAL_FIRST
        }

    // ---- Subtitle delay ----

    const val MAX_SUBTITLE_DELAY_MS = 10_000L

    fun clampSubtitleDelay(ms: Long): Long =
        ms.coerceIn(-MAX_SUBTITLE_DELAY_MS, MAX_SUBTITLE_DELAY_MS)

    /** "+0.50s" / "-1.25s" / "0s" — positive means subtitles later. */
    fun subtitleDelayLabel(ms: Long): String {
        if (ms == 0L) return "0s"
        val sign = if (ms > 0) "+" else "-"
        val abs = kotlin.math.abs(ms)
        return "%s%d.%02ds".format(sign, abs / 1000, (abs % 1000) / 10)
    }

    // ---- Track labels ----

    /** Friendly codec name from a Media3 codecs/mime string. */
    fun friendlyCodec(codecsOrMime: String?): String {
        val raw = codecsOrMime.orEmpty().lowercase()
        return when {
            raw.isBlank() -> ""
            raw.startsWith("avc") || raw.contains("h264") ||
                raw.contains("avc1") -> "H.264"
            raw.startsWith("hev") || raw.startsWith("hvc") ||
                raw.contains("hevc") || raw.contains("h265") -> "HEVC"
            raw.startsWith("av01") || raw.contains("av1") -> "AV1"
            raw.contains("vp9") || raw.startsWith("vp09") -> "VP9"
            raw.contains("vp8") -> "VP8"
            raw.contains("mp4a") || raw.contains("aac") -> "AAC"
            raw.contains("ac-3") || raw.contains("ac3") ||
                raw.contains("eac3") || raw.contains("ec-3") ->
                if (raw.contains("eac") || raw.contains("ec-3")) {
                    "Dolby Digital+"
                } else {
                    "Dolby Digital"
                }
            raw.contains("dts") -> "DTS"
            raw.contains("opus") -> "Opus"
            raw.contains("vorbis") -> "Vorbis"
            raw.contains("flac") -> "FLAC"
            raw.contains("mp3") || raw.contains("mpeg") &&
                raw.contains("audio") -> "MP3"
            raw.contains("subrip") || raw.contains("srt") -> "SRT"
            raw.contains("vtt") -> "WebVTT"
            raw.contains("ssa") || raw.contains("ass") -> "ASS"
            raw.contains("ttml") -> "TTML"
            raw.contains("pgs") || raw.contains("hdmv") -> "PGS"
            else -> codecsOrMime.orEmpty()
                .substringAfterLast('/').uppercase()
        }
    }

    data class AudioCandidate(
        val index: Int,
        val supported: Boolean,
        val selected: Boolean,
        val language: String?,
        val channelCount: Int,
        val isDefault: Boolean,
    )

    /**
     * Rescue choice when no supported audio track is selected
     * (a preferred/session language can point at an unsupported
     * codec and leave a title silent). Returns candidate index
     * or -1 when selection is already healthy / nothing can
     * play. Language match first, then stream default, then
     * stereo (safest on phone speakers), then first supported.
     */
    fun audioRescueIndex(
        candidates: List<AudioCandidate>,
        preferredLanguage: String,
    ): Int {
        if (candidates.any { it.selected && it.supported }) {
            return -1
        }
        val supported = candidates.filter { it.supported }
        if (supported.isEmpty()) return -1
        val wanted = preferredLanguage.trim().lowercase()
        val languageMatch = supported.firstOrNull {
            wanted.isNotBlank() &&
                it.language?.lowercase()?.startsWith(wanted) == true
        }
        return (languageMatch
            ?: supported.firstOrNull { it.isDefault }
            ?: supported.firstOrNull { it.channelCount == 2 }
            ?: supported.first()).index
    }

    fun channelLayout(channelCount: Int): String = when (channelCount) {
        1 -> "Mono"
        2 -> "Stereo"
        6 -> "5.1"
        8 -> "7.1"
        else -> if (channelCount > 0) "${channelCount}ch" else ""
    }

    /**
     * One track row: "Arabic · AAC · 5.1 · 192 kbps" instead of
     * raw "ar · mp4a.40.2". Unsupported tracks say so in the
     * subtitle and render grey/disabled in the sheet.
     */
    fun trackLabel(
        label: String?,
        languageDisplay: String,
        languageCode: String?,
        codecs: String?,
        channelCount: Int = 0,
        bitrate: Int = 0,
        index: Int = 0,
    ): String {
        val name = label?.takeIf { it.isNotBlank() }
            ?: languageDisplay.takeIf { it.isNotBlank() }
            ?: languageCode?.takeIf {
                it.isNotBlank() && !it.equals("und", true)
            }?.uppercase()
            ?: "Track ${index + 1}"
        val parts = mutableListOf(name)
        // Keep the language visible when the stream's own label
        // doesn't already say it.
        if (languageDisplay.isNotBlank() &&
            !name.contains(languageDisplay, ignoreCase = true)
        ) {
            parts += languageDisplay
        }
        friendlyCodec(codecs).takeIf { it.isNotBlank() }?.let { parts += it }
        channelLayout(channelCount).takeIf { it.isNotBlank() }
            ?.let { parts += it }
        if (bitrate > 0) parts += "${bitrate / 1000} kbps"
        return parts.distinct().joinToString(" · ")
    }
}

/** Mutable holder so delay changes apply live without a rebuild. */
class SubtitleDelayHolder(@Volatile var delayMs: Long = 0L)

/**
 * Text renderer that shifts cue timing by the user's subtitle
 * delay (positive = subtitles later). TextRenderer is final, so
 * this delegates everything and only offsets the render position.
 * It is installed ONLY while delay != 0 — at the default 0 the
 * player is built with the exact stock renderers factory, so a
 * delay bug can never break normal playback (same rule as the
 * audio-delay processor). On any error while installed, the
 * player rebuilds stock once before recovery steps run.
 */
@androidx.media3.common.util.UnstableApi
class DelayedTextRenderer(
    private val delegate: TextRenderer,
    private val holder: SubtitleDelayHolder,
) : Renderer by delegate {

    private fun shifted(positionUs: Long): Long =
        positionUs - holder.delayMs * 1_000L

    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        delegate.render(shifted(positionUs), elapsedRealtimeUs)
    }

    override fun getDurationToProgressUs(
        positionUs: Long,
        elapsedRealtimeUs: Long,
    ): Long = delegate.getDurationToProgressUs(
        shifted(positionUs), elapsedRealtimeUs,
    )
}

/** Stats overlay / stream-info formatting (v2). Pure. */
object PlaybackStats {

    data class Snapshot(
        val stateLabel: String,
        val formatLabel: String,
        val serverLabel: String,
        val videoWidth: Int = 0,
        val videoHeight: Int = 0,
        val frameRate: Float = 0f,
        val videoBitrateKbps: Int = 0,
        val videoCodec: String = "",
        val audioCodec: String = "",
        val audioSampleRate: Int = 0,
        val audioChannels: Int = 0,
        val audioBitrateKbps: Int = 0,
        val bufferedAheadMs: Long = 0L,
        val bufferedPercent: Int = 0,
        val bandwidthKbps: Int = 0,
        val droppedFrames: Int = 0,
        val speed: Float = 1f,
        val channelNumber: Int = 0,
        val recoveryAttempts: Int = 0,
    )

    fun formatLabel(url: String, ext: String): String = when {
        PlaybackRecovery.isLocalUrl(url) -> "Downloaded file"
        url.contains(".m3u8", true) -> "HLS"
        url.contains(".mpd", true) -> "DASH"
        PlaybackRecovery.liveFormatOf(url) == StreamFormat.TS -> "TS"
        ext.isNotBlank() -> ext.uppercase()
        else -> "Stream"
    }

    fun serverLabel(activeUrl: String, primaryUrl: String): String {
        if (PlaybackRecovery.isLocalUrl(activeUrl)) return "On device"
        val active = PlaybackRecovery.hostOf(activeUrl)
        val primary = PlaybackRecovery.hostOf(primaryUrl)
        return if (active.isNotBlank() && primary.isNotBlank() &&
            !active.equals(primary, ignoreCase = true)
        ) {
            "Backup server"
        } else {
            "Primary server"
        }
    }

    /** Overlay lines; unknown values are omitted, never faked. */
    fun overlayLines(s: Snapshot): List<String> = buildList {
        add(
            listOf(s.stateLabel, s.formatLabel, s.serverLabel)
                .filter { it.isNotBlank() }.joinToString(" · ")
        )
        if (s.videoWidth > 0 && s.videoHeight > 0) {
            add(buildString {
                append("${s.videoWidth}×${s.videoHeight}")
                if (s.frameRate > 0) {
                    append(" @ ${trimRate(s.frameRate)}fps")
                }
                if (s.videoCodec.isNotBlank()) append(" · ${s.videoCodec}")
                if (s.videoBitrateKbps > 0) {
                    append(" · ${s.videoBitrateKbps} kbps")
                }
            })
        }
        if (s.audioCodec.isNotBlank() || s.audioSampleRate > 0) {
            add(buildString {
                append("Audio")
                if (s.audioCodec.isNotBlank()) append(" ${s.audioCodec}")
                PlaybackRecovery.channelLayout(s.audioChannels)
                    .takeIf { it.isNotBlank() }?.let { append(" · $it") }
                if (s.audioSampleRate > 0) append(" · ${s.audioSampleRate}Hz")
                if (s.audioBitrateKbps > 0) {
                    append(" · ${s.audioBitrateKbps} kbps")
                }
            })
        }
        add(buildString {
            append("Buffer ahead ${formatSeconds(s.bufferedAheadMs)}")
            append(" (${s.bufferedPercent}%)")
            if (s.bandwidthKbps > 0) {
                append(" · net ~${formatKbps(s.bandwidthKbps)}")
            }
            if (s.droppedFrames > 0) append(" · dropped ${s.droppedFrames}")
        })
        add(buildString {
            append("${trimRate(s.speed)}x")
            if (s.channelNumber > 0) append(" · CH ${s.channelNumber}")
            if (s.recoveryAttempts > 0) {
                append(" · recovered ×${s.recoveryAttempts}")
            }
        })
    }

    fun formatSeconds(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        return if (clamped < 60_000L) {
            "%.1fs".format(clamped / 1000.0)
        } else {
            "${clamped / 60_000}m ${(clamped % 60_000) / 1000}s"
        }
    }

    fun formatKbps(kbps: Int): String =
        if (kbps >= 1000) "%.1f Mbps".format(kbps / 1000.0)
        else "$kbps kbps"

    private fun trimRate(value: Float): String =
        if (value == value.toInt().toFloat()) {
            value.toInt().toString()
        } else {
            "%.2f".format(value).trimEnd('0').trimEnd('.')
        }
}

/** Item 7 playback intelligence decisions. No automatic quality or
 * version picking: manual quality stays manual, recovery only. */
object PlaybackIntelligence {
    data class ZapDecision(val loadNow: Boolean, val accumulatedDelta: Int, val settleMs: Long)
    /** First zap loads instantly; rapid follow-ups coalesce so a
     * surfing burst opens one settled stream, freeing max-1 slot. */
    fun zap(lastZapAtMs: Long, nowMs: Long, pendingDelta: Int, delta: Int): ZapDecision =
        if (lastZapAtMs == 0L || nowMs - lastZapAtMs > 600L) {
            ZapDecision(true, delta, 0L)
        } else {
            ZapDecision(false, pendingDelta + delta, 300L)
        }

    fun shouldSeekLiveEdge(errorCode: Int, alreadyTried: Boolean): Boolean =
        errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && !alreadyTried

    /** Hashed channel -> backup-server memory (no URL/host stored). */
    fun updateServerMemory(raw: String, channelKey: String, useBackup: Boolean): String {
        val map = raw.split(';').mapNotNull {
            val p = it.split('=', limit = 2)
            if (p.size == 2 && p[0].isNotBlank()) p[0] to p[1] else null
        }.toMap().toMutableMap()
        if (useBackup) map[channelKey] = "backup" else map.remove(channelKey)
        return map.entries.toList().takeLast(100).joinToString(";") { "${it.key}=${it.value}" }
    }
    fun prefersBackup(raw: String, channelKey: String): Boolean =
        raw.split(';').any { it == "$channelKey=backup" }

    fun firstFrameMs(startedAtMs: Long, readyAtMs: Long): Long =
        if (startedAtMs <= 0L || readyAtMs < startedAtMs) -1L else readyAtMs - startedAtMs
}

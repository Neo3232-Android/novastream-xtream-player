package com.neo.novastream.data

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Catch-up (archive / timeshift) programme logic + M3U catch-up URL
 * building (Batch B). Pure Kotlin, unit-tested.
 *
 * Xtream catch-up URLs are built by [XtreamApi.timeshiftUrl]; this
 * object covers the M3U side, where the playlist itself declares how
 * an archive address is made:
 *
 *  - `catchup="default"` + `catchup-source="http://…/{utc}-{duration}.m3u8"`
 *    — the source is the full archive address template.
 *  - `catchup="append"` — the source is appended to the live URL
 *    (e.g. `?start={utc}&end={utcend}`), then variables are filled.
 *  - `catchup="shift"` — no source; `utc={start}&lutc={now}` is
 *    added to the live URL query (SIPTV style).
 *  - `catchup="flussonic"` (+ `-hls`/`-ts`/`-dash`, `fs`) — the
 *    archive file name is derived from the live file name.
 *  - `catchup="xc"` — the live URL is an Xtream URL; the archive is
 *    the panel's `/timeshift/…` address built from it.
 *
 * Template variables follow the common player conventions:
 * `{utc}`/`${start}` programme start (unix seconds), `{utcend}`/
 * `${end}` end, `{lutc}`/`${now}` now, `{duration}` length in
 * seconds (`{duration:60}` = minutes), `{offset}` seconds since
 * the programme started, `{Y}{m}{d}{H}{M}{S}` start parts in the
 * device time zone, formatted forms `{utc:YmdHMS}`,
 * `${start:YmdHMS}`, `${(b)yyyyMMddHHmmss}` / `${(e)…}`.
 *
 * `catchup-correction` (hours) is subtracted from programme times
 * before substitution, for archives whose clock disagrees with
 * the guide. Nothing here logs a URL — templates can carry
 * credentials, exactly like the live URL they came from.
 */
object Catchup {

    /** How a programme sits relative to now + the archive window. */
    enum class ProgrammeState {
        /** Finished, inside the archive window: playable. */
        PAST_PLAYABLE,
        /** On air now, archive channel: Start Over / Go Live. */
        NOW,
        /** Not started yet. */
        FUTURE,
        /** Finished before the archive window starts. */
        TOO_OLD,
        /** Channel has no archive. */
        NO_ARCHIVE,
    }

    fun programmeState(
        item: StreamItem,
        program: EpgProgram,
        nowEpochSec: Long,
    ): ProgrammeState {
        if (!item.tvArchive) return ProgrammeState.NO_ARCHIVE
        if (program.start > nowEpochSec) return ProgrammeState.FUTURE
        if (nowEpochSec < program.end) return ProgrammeState.NOW
        val days = item.archiveDurationDays.coerceAtLeast(1)
        val windowStart = nowEpochSec - days * 86_400L
        // A programme that started inside the window is playable
        // even if it straddles the window edge.
        return if (program.start >= windowStart) {
            ProgrammeState.PAST_PLAYABLE
        } else {
            ProgrammeState.TOO_OLD
        }
    }

    /** The programme on air at [nowEpochSec], or null. */
    fun nowProgramme(
        programs: List<EpgProgram>,
        nowEpochSec: Long,
    ): EpgProgram? = programs.firstOrNull {
        it.start <= nowEpochSec && nowEpochSec < it.end
    }

    /** The next programme after [nowEpochSec], or null. */
    fun nextProgramme(
        programs: List<EpgProgram>,
        nowEpochSec: Long,
    ): EpgProgram? = programs
        .filter { it.start > nowEpochSec }
        .minByOrNull { it.start }

    /**
     * Programmes grouped by local calendar day, oldest day first,
     * each day in start order. Days are epoch seconds of local
     * midnight. Only days inside [archiveDays] back (plus today,
     * which also carries future programmes) are kept, so the
     * browser never offers a day the archive cannot serve.
     */
    fun groupByDay(
        programs: List<EpgProgram>,
        nowEpochSec: Long,
        archiveDays: Int,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): List<Pair<Long, List<EpgProgram>>> {
        val days = archiveDays.coerceIn(1, 31)
        val today = localMidnight(nowEpochSec, timeZone)
        val earliest = today - (days - 1) * 86_400L
        return programs
            .filter { it.end > it.start }
            .groupBy { localMidnight(it.start, timeZone) }
            .filterKeys { it in earliest..today }
            .entries
            .sortedBy { it.key }
            .map { (day, list) -> day to list.sortedBy { it.start } }
    }

    fun localMidnight(epochSec: Long, timeZone: TimeZone): Long {
        val cal = Calendar.getInstance(timeZone)
        cal.timeInMillis = epochSec * 1000L
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis / 1000L
    }

    /**
     * Minutes to request from an Xtream timeshift for [program].
     * Past programme: its full length. Start Over (still on air):
     * the elapsed part plus a 15-minute tail so pausing does not
     * run off the end immediately, capped at the full length —
     * requesting the un-recorded future part makes some panels
     * stall or error instead of serving the archive.
     */
    fun xtreamDurationMinutes(
        program: EpgProgram,
        nowEpochSec: Long,
    ): Int {
        val fullSec = (program.end - program.start).coerceAtLeast(60L)
        val wantedSec = if (nowEpochSec < program.end) {
            val elapsed = (nowEpochSec - program.start).coerceAtLeast(0L)
            minOf(fullSec, elapsed + 15L * 60L)
        } else {
            fullSec
        }
        return ((wantedSec + 59L) / 60L).toInt().coerceIn(1, 720)
    }

    /** True when this channel can produce a catch-up URL at all. */
    fun canBuildUrl(item: StreamItem): Boolean {
        if (!item.tvArchive) return false
        if (item.directUrl.isBlank()) return true // Xtream profile
        val type = item.catchupType.lowercase()
        return when {
            type == "none" -> false
            item.catchupSource.isNotBlank() -> true
            type.isNotBlank() -> true
            // Archive days declared with no mode: shift is the
            // generic attempt every player falls back to.
            item.archiveDurationDays > 0 -> true
            else -> false
        }
    }

    /**
     * Build the M3U catch-up URL for [program] on [item], or null
     * when the playlist declares nothing usable. [nowEpochSec] is
     * injected for tests.
     */
    fun m3uUrl(
        item: StreamItem,
        program: EpgProgram,
        nowEpochSec: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String? {
        val live = item.directUrl.trim()
        if (live.isBlank() || !item.tvArchive) return null
        val correctionSec =
            (item.catchupCorrectionHours * 3600.0).toLong()
        val start = program.start - correctionSec
        val end = program.end - correctionSec
        val type = item.catchupType.trim().lowercase()
        val source = item.catchupSource.trim()
        if (type == "none") return null

        fun fill(template: String): String =
            fillTemplate(template, start, end, nowEpochSec, timeZone)

        val base = when {
            type == "append" -> {
                if (source.isBlank()) return null
                live + source
            }
            type == "shift" || (type.isBlank() && source.isBlank()) -> {
                val sep = if ('?' in live) "&" else "?"
                "$live${sep}utc=$start&lutc=$nowEpochSec"
            }
            type == "xc" -> return xcUrl(live, start, end, timeZone)
            type.startsWith("flussonic") || type == "fs" -> {
                val target = source.ifBlank { live }
                flussonicUrl(target, type, start, end - start)
                    ?: return null
            }
            // default / vod / unknown-with-source: the source is
            // the whole archive address. A relative source is
            // appended to the live URL (common in the wild).
            source.isNotBlank() -> {
                if (source.startsWith("http://", true) ||
                    source.startsWith("https://", true)
                ) {
                    source
                } else {
                    live + source
                }
            }
            else -> return null
        }
        val filled = fill(base)
        return filled.takeIf {
            it.startsWith("http://", true) ||
                it.startsWith("https://", true)
        }
    }

    /**
     * Xtream archive address derived from an M3U live URL:
     * `…/live/USER/PASS/123.ts` (or `…/USER/PASS/123.ts`) becomes
     * `…/timeshift/USER/PASS/{minutes}/yyyy-MM-dd:HH-mm/123.ts`.
     * The start is formatted in the device time zone, matching
     * [XtreamApi.timeshiftUrl].
     */
    fun xcUrl(
        liveUrl: String,
        startEpochSec: Long,
        endEpochSec: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String? {
        val clean = liveUrl.substringBefore('?').substringBefore('#')
        val schemeEnd = clean.indexOf("://")
        if (schemeEnd < 0) return null
        val pathStart = clean.indexOf('/', schemeEnd + 3)
        if (pathStart < 0) return null
        val origin = clean.substring(0, pathStart)
        val segments = clean.substring(pathStart + 1)
            .split('/').filter { it.isNotBlank() }
        // [live, user, pass, id.ext] or [user, pass, id.ext]
        val parts = when {
            segments.size >= 4 &&
                segments[segments.size - 4]
                    .equals("live", ignoreCase = true) ->
                segments.takeLast(3)
            segments.size >= 3 -> segments.takeLast(3)
            else -> return null
        }
        val (user, pass, file) = parts
        val streamId = file.substringBeforeLast('.')
        if (streamId.isBlank() || user.isBlank() || pass.isBlank()) {
            return null
        }
        val minutes = (((endEpochSec - startEpochSec)
            .coerceAtLeast(60L) + 59L) / 60L).toInt().coerceIn(1, 720)
        val fmt = SimpleDateFormat("yyyy-MM-dd:HH-mm", Locale.US)
        fmt.timeZone = timeZone
        val startText = fmt.format(Date(startEpochSec * 1000L))
        return "$origin/timeshift/$user/$pass/$minutes/" +
            "$startText/$streamId.ts"
    }

    /**
     * Flussonic archive file naming. HLS: `index.m3u8` becomes
     * `archive-{start}-{duration}.m3u8`, `video.m3u8` becomes
     * `video-{start}-{duration}.m3u8`, any other `.m3u8` becomes
     * `timeshift_abs-{start}.m3u8`. TS: `timeshift_abs-{start}.ts`.
     * DASH: `archive-{start}-{duration}.mpd`. Query strings on the
     * live URL (tokens) are preserved.
     */
    fun flussonicUrl(
        url: String,
        type: String,
        startEpochSec: Long,
        durationSec: Long,
    ): String? {
        val queryIndex = url.indexOf('?')
        val path = if (queryIndex >= 0) url.substring(0, queryIndex) else url
        val query = if (queryIndex >= 0) url.substring(queryIndex) else ""
        val slash = path.lastIndexOf('/')
        if (slash < 0) return null
        val dir = path.substring(0, slash + 1)
        val file = path.substring(slash + 1)
        val duration = durationSec.coerceAtLeast(1L)
        val mode = when {
            type == "flussonic-hls" -> "hls"
            type == "flussonic-ts" || type == "fs" -> "ts"
            type == "flussonic-dash" -> "dash"
            file.endsWith(".mpd", true) -> "dash"
            file.endsWith(".ts", true) -> "ts"
            else -> "hls"
        }
        val archiveFile = when (mode) {
            "ts" -> "timeshift_abs-$startEpochSec.ts"
            "dash" -> "archive-$startEpochSec-$duration.mpd"
            else -> when {
                file.equals("index.m3u8", true) ->
                    "archive-$startEpochSec-$duration.m3u8"
                file.equals("video.m3u8", true) ->
                    "video-$startEpochSec-$duration.m3u8"
                file.endsWith(".m3u8", true) ->
                    "timeshift_abs-$startEpochSec.m3u8"
                else -> return null
            }
        }
        return dir + archiveFile + query
    }

    /** Fill every known template variable in [template]. */
    fun fillTemplate(
        template: String,
        startEpochSec: Long,
        endEpochSec: Long,
        nowEpochSec: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        var out = template
        val durationSec = (endEpochSec - startEpochSec).coerceAtLeast(0L)
        val offsetSec = (nowEpochSec - startEpochSec).coerceAtLeast(0L)

        // Formatted forms first (they contain the plain names).
        out = Regex("""\$\{\(b\)([^}]+)\}|\{\(b\)([^}]+)\}""")
            .replace(out) { m ->
                formatStamp(
                    m.groupValues[1].ifBlank { m.groupValues[2] },
                    startEpochSec, timeZone,
                )
            }
        out = Regex("""\$\{\(e\)([^}]+)\}|\{\(e\)([^}]+)\}""")
            .replace(out) { m ->
                formatStamp(
                    m.groupValues[1].ifBlank { m.groupValues[2] },
                    endEpochSec, timeZone,
                )
            }
        out = Regex(
            """(?i)\{(utc|utcend|lutc):([A-Za-z]+)\}""" +
                """|\$\{(start|end|now):([A-Za-z]+)\}""",
        ).replace(out) { m ->
            val name = m.groupValues[1].ifBlank { m.groupValues[3] }
                .lowercase()
            val pattern = m.groupValues[2].ifBlank { m.groupValues[4] }
            val epoch = when (name) {
                "utcend", "end" -> endEpochSec
                "lutc", "now" -> nowEpochSec
                else -> startEpochSec
            }
            // {utc:…} is UTC; ${start:…} is device time.
            val zone = if (m.groupValues[1].isNotBlank()) {
                TimeZone.getTimeZone("UTC")
            } else {
                timeZone
            }
            formatStamp(pattern, epoch, zone)
        }
        // {duration:60} = whole minutes (divisor form).
        out = Regex("""(?i)\$\{duration:(\d+)\}|\{duration:(\d+)\}""")
            .replace(out) { m ->
                val divisor = m.groupValues[1]
                    .ifBlank { m.groupValues[2] }.toLongOrNull()
                    ?.coerceAtLeast(1L) ?: 1L
                ((durationSec + divisor - 1L) / divisor).toString()
            }

        val cal = Calendar.getInstance(timeZone).apply {
            timeInMillis = startEpochSec * 1000L
        }
        fun part(field: Int, width: Int = 2): String =
            cal.get(field).toString().padStart(width, '0')
        val replacements = listOf(
            "\${start}" to startEpochSec.toString(),
            "{utc}" to startEpochSec.toString(),
            "{start}" to startEpochSec.toString(),
            "\${end}" to endEpochSec.toString(),
            "{utcend}" to endEpochSec.toString(),
            "{end}" to endEpochSec.toString(),
            "\${now}" to nowEpochSec.toString(),
            "\${timestamp}" to nowEpochSec.toString(),
            "{lutc}" to nowEpochSec.toString(),
            "{current_utc}" to nowEpochSec.toString(),
            "{now}" to nowEpochSec.toString(),
            "\${duration}" to durationSec.toString(),
            "{duration}" to durationSec.toString(),
            "\${durmin}" to ((durationSec + 59L) / 60L).toString(),
            "\${offset}" to offsetSec.toString(),
            "{offset}" to offsetSec.toString(),
            "{Y}" to part(Calendar.YEAR, 4),
            "{m}" to part(Calendar.MONTH).let {
                (cal.get(Calendar.MONTH) + 1).toString().padStart(2, '0')
            },
            "{d}" to part(Calendar.DAY_OF_MONTH),
            "{H}" to part(Calendar.HOUR_OF_DAY),
            "{M}" to part(Calendar.MINUTE),
            "{S}" to part(Calendar.SECOND),
        )
        for ((token, value) in replacements) {
            out = out.replace(token, value, ignoreCase = true)
        }
        return out
    }

    /**
     * One formatted timestamp. Accepts Java patterns
     * (`yyyyMMddHHmmss`), the compact letter form (`YmdHMS`), and
     * the `10`/`13` epoch-digit forms. Unknown patterns are
     * returned as-is rather than guessed.
     */
    fun formatStamp(
        pattern: String,
        epochSec: Long,
        timeZone: TimeZone,
    ): String {
        val trimmed = pattern.trim()
        when (trimmed.lowercase()) {
            "10", "unix", "epoch", "timestamp" ->
                return epochSec.toString()
            "13" -> return (epochSec * 1000L).toString()
        }
        val javaPattern = if (trimmed.all { it in "YmdHMS" } &&
            trimmed.length in 4..14
        ) {
            buildString {
                for (ch in trimmed) {
                    append(
                        when (ch) {
                            'Y' -> "yyyy"
                            'm' -> "MM"
                            'd' -> "dd"
                            'H' -> "HH"
                            'M' -> "mm"
                            else -> "ss"
                        },
                    )
                }
            }
        } else {
            trimmed
        }
        return runCatching {
            val fmt = SimpleDateFormat(javaPattern, Locale.US)
            fmt.timeZone = timeZone
            fmt.format(Date(epochSec * 1000L))
        }.getOrDefault(pattern)
    }
}

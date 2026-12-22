package com.neo.novastream.data

/**
 * EPG guide-grid model (audit P2, subset G): turns the flat
 * per-channel programme lists the app already fetches
 * ([XtreamApi.shortEpg]/[XtreamApi.fullEpg] for Xtream,
 * [M3uEpg.parseGuide] for XMLTV) into window-clipped rows a guide
 * screen can render directly, plus now/next, search and reminder
 * construction. Pure logic only — no fetching, no UI, no design
 * decisions; the parent wires rows into the exact-design guide.
 *
 * Provider data is messy, so [normalize] is the contract every
 * row satisfies: programmes sorted by start, invalid spans
 * dropped, exact duplicates removed, overlaps resolved (the
 * later-starting programme wins; a same-start longer programme
 * wins over a shorter one), and gaps inside the window filled
 * with explicit gap cells so a grid never has holes to guess at.
 */
object EpgGuide {

    /** One renderable slice of a row, clipped to the window. */
    data class Cell(
        /** Null for a gap (no programme data covers this slice). */
        val program: EpgProgram?,
        val startEpochSec: Long,
        val endEpochSec: Long,
        /** 0f..1f through the programme at `now`; 0 for gaps/future. */
        val progress: Float,
        val isNow: Boolean,
    ) {
        val isGap: Boolean get() = program == null
        val durationSec: Long get() = endEpochSec - startEpochSec
    }

    data class Row(
        val channel: StreamItem,
        val cells: List<Cell>,
        val nowProgram: EpgProgram?,
        val nextProgram: EpgProgram?,
    )

    data class SearchHit(
        val channel: StreamItem,
        val program: EpgProgram,
        val isNow: Boolean,
    )

    /** Key programmes are filed under for [channel]: the XMLTV
     *  tvg-id when the provider gave one, else the stream id
     *  (Xtream EPG is fetched per stream id). */
    fun guideKey(channel: StreamItem): String =
        channel.epgChannelId.ifBlank { channel.id }

    /**
     * Clean one channel's programmes: drop blank/invalid spans,
     * sort, dedupe, resolve overlaps. The result is a set of
     * non-overlapping programmes in start order.
     */
    fun normalize(programs: List<EpgProgram>): List<EpgProgram> {
        val valid = programs
            .filter { it.end > it.start && it.title.isNotBlank() }
            .distinctBy { Triple(it.start, it.end, it.title) }
            // Same start: longest first, so it wins the overlap pass.
            .sortedWith(compareBy({ it.start }, { -it.end }))
        val out = ArrayList<EpgProgram>(valid.size)
        for (program in valid) {
            val last = out.lastOrNull()
            when {
                last == null || program.start >= last.end ->
                    out += program
                program.start == last.start -> Unit // shorter twin loses
                else -> {
                    // Later start wins: truncate the earlier span.
                    // (program.start > last.start here, so the
                    // truncated span stays valid.)
                    out[out.lastIndex] = last.copy(end = program.start)
                    out += program
                }
            }
        }
        return out
    }

    /** The programme on air at [nowEpochSec], and the one after it. */
    fun nowNext(
        programs: List<EpgProgram>,
        nowEpochSec: Long,
    ): Pair<EpgProgram?, EpgProgram?> {
        val sorted = normalize(programs)
        val now = sorted.firstOrNull {
            nowEpochSec >= it.start && nowEpochSec < it.end
        }
        val next = sorted.firstOrNull { it.start > nowEpochSec }
        return now to next
    }

    /** 0f before start, 1f at/after end, linear in between. */
    fun progressFraction(program: EpgProgram, nowEpochSec: Long): Float {
        if (program.end <= program.start) return 0f
        val fraction = (nowEpochSec - program.start).toFloat() /
            (program.end - program.start).toFloat()
        return fraction.coerceIn(0f, 1f)
    }

    /**
     * Build guide rows for [channels] over
     * [windowStartEpochSec]..[windowEndEpochSec].
     * [programsByKey] is keyed by [guideKey] (XMLTV channel id or
     * stream id); a channel with no entry gets one full-window
     * gap cell, never an empty row. Cells tile the whole window
     * with no holes and no overlaps, in start order.
     */
    fun build(
        channels: List<StreamItem>,
        programsByKey: Map<String, List<EpgProgram>>,
        windowStartEpochSec: Long,
        windowEndEpochSec: Long,
        nowEpochSec: Long,
    ): List<Row> {
        require(windowEndEpochSec > windowStartEpochSec) {
            "guide window must be positive"
        }
        return channels.map { channel ->
            val programs = normalize(
                programsByKey[guideKey(channel)]
                    ?: programsByKey[channel.id]
                    ?: emptyList(),
            )
            val (nowProgram, nextProgram) = nowNext(programs, nowEpochSec)
            Row(
                channel = channel,
                cells = cells(programs, windowStartEpochSec,
                    windowEndEpochSec, nowEpochSec),
                nowProgram = nowProgram,
                nextProgram = nextProgram,
            )
        }
    }

    private fun cells(
        programs: List<EpgProgram>,
        windowStart: Long,
        windowEnd: Long,
        now: Long,
    ): List<Cell> {
        val out = ArrayList<Cell>()
        var cursor = windowStart
        for (program in programs) {
            if (program.end <= windowStart) continue
            if (program.start >= windowEnd) break
            val start = maxOf(program.start, windowStart)
            val end = minOf(program.end, windowEnd)
            if (start > cursor) {
                out += gapCell(cursor, start, now)
            }
            out += Cell(
                program = program,
                startEpochSec = start,
                endEpochSec = end,
                progress = progressFraction(program, now),
                isNow = now >= program.start && now < program.end,
            )
            cursor = end
        }
        if (cursor < windowEnd) out += gapCell(cursor, windowEnd, now)
        return out
    }

    private fun gapCell(start: Long, end: Long, now: Long): Cell = Cell(
        program = null,
        startEpochSec = start,
        endEpochSec = end,
        progress = 0f,
        isNow = now >= start && now < end,
    )

    /**
     * Search current/future programmes across [rows] by title,
     * description or channel name (case-insensitive substring;
     * Arabic text matches as-is). Past programmes never match —
     * a guide search answers "what can I still watch/record".
     */
    fun search(
        rows: List<Row>,
        query: String,
        nowEpochSec: Long,
        limit: Int = 50,
    ): List<SearchHit> {
        val needle = query.trim().lowercase()
        if (needle.isEmpty() || limit <= 0) return emptyList()
        val hits = ArrayList<SearchHit>()
        for (row in rows) {
            for (cell in row.cells) {
                val program = cell.program ?: continue
                if (program.end <= nowEpochSec) continue
                if (program.title.lowercase().contains(needle) ||
                    program.description.lowercase().contains(needle) ||
                    row.channel.name.lowercase().contains(needle)
                ) {
                    hits += SearchHit(row.channel, program, cell.isNow)
                }
            }
        }
        return hits
            .distinctBy { Triple(it.channel.id, it.program.start, it.program.title) }
            .sortedBy { it.program.start }
            .take(limit)
    }

    // ---------------------------------------------------------- reminders

    /** Deterministic reminder id: re-adding the same programme on
     *  the same channel/profile replaces, never duplicates. */
    fun reminderId(profileId: String, channelId: String, startEpochSec: Long): String =
        "epg:$profileId:$channelId:$startEpochSec"

    /**
     * Build the [EpgReminder] for [program] on [channel], or null
     * when it is already too late to arm (the existing
     * [ReminderScheduler] lead time has passed). Caller persists
     * via Store.saveReminders and arms via ReminderScheduler —
     * the same path AppViewModel.addReminder uses today.
     */
    fun reminderFor(
        profileId: String,
        channel: StreamItem,
        program: EpgProgram,
        nowMs: Long,
    ): EpgReminder? {
        ReminderScheduler.triggerMs(program.start, nowMs) ?: return null
        return EpgReminder(
            id = reminderId(profileId, channel.id, program.start),
            profileId = profileId,
            channelId = channel.id,
            channelName = channel.name,
            programTitle = program.title,
            startEpochSec = program.start,
        )
    }

    fun hasReminder(
        reminders: List<EpgReminder>,
        profileId: String,
        channelId: String,
        startEpochSec: Long,
    ): Boolean = reminders.any {
        it.id == reminderId(profileId, channelId, startEpochSec)
    }

    /**
     * Add-or-remove [reminder] in [reminders], pruning ones whose
     * trigger already passed and capping the list at [cap]
     * (soonest kept). Returns the new list plus whether the
     * reminder is now present, so the caller can arm/cancel the
     * alarm to match.
     */
    fun toggleReminder(
        reminders: List<EpgReminder>,
        reminder: EpgReminder,
        nowMs: Long,
        cap: Int = MAX_REMINDERS,
    ): Pair<List<EpgReminder>, Boolean> {
        val present = reminders.any { it.id == reminder.id }
        val next = if (present) {
            reminders.filterNot { it.id == reminder.id }
        } else {
            reminders.filterNot { it.id == reminder.id } + reminder
        }
        val kept = ReminderScheduler.futureReminders(next, nowMs)
            .sortedBy { it.startEpochSec }
            .take(cap.coerceAtLeast(0))
        return kept to (!present && kept.any { it.id == reminder.id })
    }

    const val MAX_REMINDERS = 200
}

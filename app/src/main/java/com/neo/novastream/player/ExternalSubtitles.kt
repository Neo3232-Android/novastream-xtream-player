package com.neo.novastream.player

import com.neo.novastream.data.SubtitleSearch

/**
 * Searched/local subtitles rendered by Streamora itself.
 *
 * The old path put the subtitle file into a replacement
 * MediaItem. That discarded ExoPlayer's buffer, closed the
 * working stream, opened a fresh max-1 connection and seeked
 * back to the same spot; a user seek during that reload could
 * leave the account slot occupied by the dying connection and
 * stall the new one. Parsing cues once and drawing the active
 * cue as an overlay makes applying subtitles instant and has
 * no effect at all on the stream connection or buffer.
 */
object ExternalSubtitles {

    data class Cue(
        val startMs: Long,
        val endMs: Long,
        val text: String,
    )

    private val timing = Regex(
        """(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})\s+-->\s+""" +
            """(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})""",
    )

    /** Parse SRT/VTT/ASS/SSA bytes into sorted display cues. */
    fun parse(bytes: ByteArray, format: String): List<Cue> {
        val srt = SubtitleSearch.toSrt(bytes, format, 0L)
        if (srt.isBlank()) return emptyList()
        val cues = ArrayList<Cue>()
        for (block in srt.split(Regex("""\n\s*\n"""))) {
            val lines = block.lines()
            val timingIndex = lines.indexOfFirst { "-->" in it }
            if (timingIndex < 0) continue
            val match = timing.find(lines[timingIndex]) ?: continue
            val values = match.groupValues.drop(1).map { it.toLong() }
            val start = values[0] * 3_600_000L +
                values[1] * 60_000L + values[2] * 1_000L +
                values[3].toString().padEnd(3, '0').toLong()
            val end = values[4] * 3_600_000L +
                values[5] * 60_000L + values[6] * 1_000L +
                values[7].toString().padEnd(3, '0').toLong()
            val text = lines.drop(timingIndex + 1)
                .joinToString("\n") { it.trim() }
                .trim()
            if (text.isNotBlank() && end > start) {
                cues += Cue(start, end, text)
            }
        }
        return cues.sortedBy { it.startMs }
    }

    /**
     * Active cue text at [positionMs]. Positive [delayMs] means
     * subtitles appear later, matching the embedded-subtitle
     * delay setting. Binary search keeps this O(log n); when
     * cues overlap, the latest-started active cue wins.
     */
    fun activeText(
        cues: List<Cue>,
        positionMs: Long,
        delayMs: Long,
    ): String {
        if (cues.isEmpty()) return ""
        val cueTime = positionMs - delayMs
        var low = 0
        var high = cues.lastIndex
        var candidate = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (cues[mid].startMs <= cueTime) {
                candidate = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        if (candidate < 0) return ""
        // Overlapping cues are rare; walk back only while the
        // previous cue could still be active.
        var index = candidate
        while (index >= 0 && candidate - index < 8) {
            if (cueTime < cues[index].endMs) return cues[index].text
            index--
        }
        return ""
    }
}

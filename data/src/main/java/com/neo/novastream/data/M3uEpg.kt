package com.neo.novastream.data

import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Minimal streaming XMLTV parser for M3U playlists that advertise
 * an EPG via #EXTM3U x-tvg-url. Only programmes for the requested
 * channel id are retained, so a multi-MB guide never lands in
 * memory whole. Handles the common XMLTV timestamp forms
 * ("yyyyMMddHHmmss +0200", without seconds, without offset).
 */
object M3uEpg {

    private val attrRegex = Regex("""(\w+)="([^"]*)"""")
    private val titleRegex = Regex("""<title[^>]*>(.*?)</title>""", RegexOption.DOT_MATCHES_ALL)
    private val descRegex = Regex("""<desc[^>]*>(.*?)</desc>""", RegexOption.DOT_MATCHES_ALL)

    fun parseProgrammes(
        lines: Sequence<String>,
        channelId: String,
        limit: Int = 48,
        includePast: Boolean = false,
        nowEpochSec: Long = System.currentTimeMillis() / 1000,
    ): List<EpgProgram> {
        if (channelId.isBlank()) return emptyList()
        val out = mutableListOf<EpgProgram>()
        var block: StringBuilder? = null
        for (line in lines) {
            val trimmed = line.trim()
            if (block == null) {
                if (trimmed.startsWith("<programme")) {
                    val attrs = attrRegex.findAll(trimmed)
                        .associate { it.groupValues[1] to it.groupValues[2] }
                    if (attrs["channel"] == channelId) {
                        block = StringBuilder(trimmed)
                        if (trimmed.contains("</programme>")) {
                            finish(block.toString(), out)
                            block = null
                        }
                    }
                }
            } else {
                block.append('\n').append(trimmed)
                if (trimmed.contains("</programme>")) {
                    finish(block.toString(), out)
                    block = null
                    if (!includePast && out.size >= limit * 4) break
                }
            }
        }
        val sorted = out.sortedBy { it.start }
        if (includePast) {
            // Catch-up browser: keep the archive window plus the
            // near future, bounded around now so a guide carrying
            // months of history cannot flood the list.
            val window = sorted.filter {
                it.end > nowEpochSec - 31L * 86_400L &&
                    it.start < nowEpochSec + 2L * 86_400L
            }
            return if (window.size <= limit) {
                window
            } else {
                val past = window.filter { it.end <= nowEpochSec }
                val currentAndFuture =
                    window.filter { it.end > nowEpochSec }
                (past.takeLast((limit - currentAndFuture.size)
                    .coerceAtLeast(0)) + currentAndFuture)
                    .sortedBy { it.start }
            }
        }
        val upcoming = sorted.filter { it.end > nowEpochSec }
        return (if (upcoming.isNotEmpty()) upcoming else sorted).take(limit)
    }

    /**
     * Whole-guide parse for the channel drawer + catch-up browser
     * (Batch B): one streaming pass retaining only programmes
     * overlapping [fromEpochSec]..[toEpochSec], grouped by XMLTV
     * channel id. Bounded so a huge guide cannot exhaust memory:
     * at most [MAX_GUIDE_PROGRAMMES] programmes are kept.
     */
    fun parseGuide(
        lines: Sequence<String>,
        fromEpochSec: Long,
        toEpochSec: Long,
    ): Map<String, List<EpgProgram>> {
        val byChannel = HashMap<String, MutableList<EpgProgram>>()
        var kept = 0
        var block: StringBuilder? = null
        var blockChannel = ""
        for (line in lines) {
            val trimmed = line.trim()
            if (block == null) {
                if (trimmed.startsWith("<programme")) {
                    val attrs = attrRegex.findAll(trimmed)
                        .associate { it.groupValues[1] to it.groupValues[2] }
                    val channel = attrs["channel"].orEmpty()
                    val start = parseXmltvTime(attrs["start"])
                    val stop = parseXmltvTime(attrs["stop"])
                    // Cheap window check from the open tag alone:
                    // out-of-window blocks are never accumulated.
                    val inWindow = channel.isNotBlank() &&
                        start != null && start < toEpochSec &&
                        (stop ?: (start + 1800L)) > fromEpochSec
                    if (inWindow) {
                        block = StringBuilder(trimmed)
                        blockChannel = channel
                        if (trimmed.contains("</programme>")) {
                            kept += finishInto(
                                block.toString(), blockChannel, byChannel,
                            )
                            block = null
                            if (kept >= MAX_GUIDE_PROGRAMMES) break
                        }
                    }
                }
            } else {
                block.append('\n').append(trimmed)
                if (trimmed.contains("</programme>")) {
                    kept += finishInto(
                        block.toString(), blockChannel, byChannel,
                    )
                    block = null
                    if (kept >= MAX_GUIDE_PROGRAMMES) break
                }
            }
        }
        return byChannel.mapValues { (_, list) ->
            list.sortedBy { it.start }
        }
    }

    private const val MAX_GUIDE_PROGRAMMES = 250_000

    private fun finishInto(
        block: String,
        channel: String,
        byChannel: HashMap<String, MutableList<EpgProgram>>,
    ): Int {
        val parsed = mutableListOf<EpgProgram>()
        finish(block, parsed)
        if (parsed.isEmpty()) return 0
        byChannel.getOrPut(channel) { mutableListOf() }
            .addAll(parsed)
        return parsed.size
    }

    private fun finish(block: String, out: MutableList<EpgProgram>) {
        val openTag = block.substringBefore('>')
        val attrs = attrRegex.findAll(openTag)
            .associate { it.groupValues[1] to it.groupValues[2] }
        val start = parseXmltvTime(attrs["start"]) ?: return
        val stop = parseXmltvTime(attrs["stop"]) ?: (start + 1800)
        val title = titleRegex.find(block)?.groupValues?.get(1)
            ?.let(::cleanText).orEmpty()
        if (title.isBlank()) return
        val desc = descRegex.find(block)?.groupValues?.get(1)
            ?.let(::cleanText).orEmpty()
        out += EpgProgram(
            title = title,
            description = desc,
            start = start,
            end = stop,
        )
    }

    fun cleanText(raw: String): String {
        var text = raw.trim()
        if (text.startsWith("<![CDATA[") && text.endsWith("]]>")) {
            text = text.removePrefix("<![CDATA[").removeSuffix("]]>")
        }
        return text
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&amp;", "&")
            .trim()
    }

    private val withSeconds = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
    private val withoutSeconds = DateTimeFormatter.ofPattern("yyyyMMddHHmm")

    /** XMLTV timestamp -> epoch seconds (UTC when no offset given). */
    fun parseXmltvTime(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        val parts = value.trim().split(Regex("\\s+"))
        val digits = parts[0]
        val local = runCatching {
            when (digits.length) {
                14 -> LocalDateTime.parse(digits, withSeconds)
                12 -> LocalDateTime.parse(digits, withoutSeconds)
                else -> return null
            }
        }.getOrNull() ?: return null
        val offset = parts.getOrNull(1)?.let { parseOffset(it) }
            ?: ZoneOffset.UTC
        return local.toEpochSecond(offset)
    }

    private fun parseOffset(value: String): ZoneOffset? {
        val match = Regex("""([+-])(\d{2})(\d{2})""").matchEntire(value)
            ?: return null
        val sign = if (match.groupValues[1] == "-") -1 else 1
        val hours = match.groupValues[2].toInt()
        val minutes = match.groupValues[3].toInt()
        return runCatching {
            ZoneOffset.ofHoursMinutes(sign * hours, sign * minutes)
        }.getOrNull()
    }
}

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
    ): List<EpgProgramme> {
        if (channelId.isBlank()) return emptyList()
        val out = mutableListOf<EpgProgramme>()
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
                    if (out.size >= limit * 4) break
                }
            }
        }
        val nowSec = System.currentTimeMillis() / 1000
        val sorted = out.sortedBy { it.startEpochSec }
        val upcoming = sorted.filter { it.endEpochSec > nowSec }
        return (if (upcoming.isNotEmpty()) upcoming else sorted).take(limit)
    }

    private fun finish(block: String, out: MutableList<EpgProgramme>) {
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
        out += EpgProgramme(
            title = title,
            description = desc,
            startEpochSec = start,
            endEpochSec = stop,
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

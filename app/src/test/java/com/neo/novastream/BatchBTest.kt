package com.neo.novastream

import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.Catchup
import com.neo.novastream.data.Category
import com.neo.novastream.data.ChannelDrawer
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.EpgProgram
import com.neo.novastream.data.M3uEpg
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.SubtitleSearch
import com.neo.novastream.data.XtreamApi
import com.neo.novastream.player.Dlna
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

/**
 * Batch B: channel drawer filtering, catch-up (Xtream + M3U),
 * XMLTV past programmes, Samsung DLNA Arabic subtitle sidecar
 * metadata, subtitle-to-SRT conversion, opt-in defaults.
 */
class BatchBTest {

    private val utc: TimeZone = TimeZone.getTimeZone("UTC")
    // 2025-01-01T00:00:00Z
    private val start = 1_735_689_600L
    private val end = start + 3600L
    private val now = end + 1800L
    private val program = EpgProgram("Show", "", start, end)

    private fun channel(
        id: String,
        name: String = "Channel $id",
        categoryId: String = "news",
    ) = StreamItem(id = id, name = name, categoryId = categoryId)

    private fun archiveItem(
        type: String = "",
        source: String = "",
        directUrl: String = "http://host/live/u/p/7.ts",
        correction: Double = 0.0,
    ) = StreamItem(
        id = "7",
        name = "Archive TV",
        directUrl = directUrl,
        tvArchive = true,
        archiveDurationDays = 7,
        catchupType = type,
        catchupSource = source,
        catchupCorrectionHours = correction,
    )

    // ---- opt-in defaults ----

    @Test
    fun batchBOptInsDefaultOff() {
        val settings = AppSettings()
        assertFalse(settings.backgroundAudio)
        assertFalse(settings.dlnaArabicSubtitles)
    }

    // ---- channel drawer ----

    @Test
    fun drawerTabsCategoryAndCap() {
        val channels = listOf(
            channel("1", "Alpha News", "news"),
            channel("2", "Beta Sport", "sport"),
            channel("3", "Gamma News", "news"),
            channel("4", "Delta Movies", "movies"),
        )
        val all = ChannelDrawer.filter(
            channels, ChannelDrawer.Tab.ALL, null, "",
            favoriteIds = setOf("2", "4"),
            recentIds = listOf("3", "1", "3", "missing"),
        )
        assertEquals(listOf("1", "2", "3", "4"), all.channels.map { it.id })
        assertEquals(4, all.totalMatches)

        val favorites = ChannelDrawer.filter(
            channels, ChannelDrawer.Tab.FAVORITES, null, "",
            favoriteIds = setOf("4", "2"), recentIds = emptyList(),
        )
        // Catalog order, not favorite-set order.
        assertEquals(listOf("2", "4"), favorites.channels.map { it.id })

        val recent = ChannelDrawer.filter(
            channels, ChannelDrawer.Tab.RECENT, null, "",
            favoriteIds = emptySet(),
            recentIds = listOf("3", "1", "3", "missing"),
        )
        // History order, deduplicated, unknown ids dropped.
        assertEquals(listOf("3", "1"), recent.channels.map { it.id })

        val news = ChannelDrawer.filter(
            channels, ChannelDrawer.Tab.ALL, "news", "",
            favoriteIds = emptySet(), recentIds = emptyList(),
        )
        assertEquals(listOf("1", "3"), news.channels.map { it.id })

        val capped = ChannelDrawer.filter(
            channels, ChannelDrawer.Tab.ALL, null, "",
            favoriteIds = emptySet(), recentIds = emptyList(),
            limit = 2,
        )
        assertEquals(2, capped.channels.size)
        assertEquals(4, capped.totalMatches)
    }

    @Test
    fun drawerSearchRanksAndMatches() {
        val channels = listOf(
            channel("1", "Alpha News"),
            channel("2", "Beta Sport"),
            channel("3", "News Tonight"),
        )
        val result = ChannelDrawer.filter(
            channels, ChannelDrawer.Tab.ALL, null, "news",
            favoriteIds = emptySet(), recentIds = emptyList(),
        )
        assertEquals(setOf("1", "3"), result.channels.map { it.id }.toSet())
        assertEquals(2, result.totalMatches)
    }

    @Test
    fun drawerCategoriesWithCountsKeepsOrderAndUnknownGroups() {
        val channels = listOf(
            channel("1", categoryId = "sport"),
            channel("2", categoryId = "news"),
            channel("3", categoryId = "news"),
            channel("4", categoryId = "mystery-group"),
            channel("5", categoryId = ""),
        )
        val categories = listOf(
            Category("news", "News", ContentType.LIVE),
            Category("sport", "Sport", ContentType.LIVE),
            Category("empty", "Empty", ContentType.LIVE),
        )
        val counts = ChannelDrawer.categoriesWithCounts(channels, categories)
        assertEquals(
            listOf("news" to 2, "sport" to 1, "mystery-group" to 1),
            counts.map { it.first.id to it.second },
        )
    }

    // ---- catch-up programme state / grouping ----

    @Test
    fun programmeStates() {
        val item = archiveItem()
        assertEquals(
            Catchup.ProgrammeState.PAST_PLAYABLE,
            Catchup.programmeState(item, program, now),
        )
        assertEquals(
            Catchup.ProgrammeState.NOW,
            Catchup.programmeState(item, program, start + 60),
        )
        assertEquals(
            Catchup.ProgrammeState.FUTURE,
            Catchup.programmeState(item, program, start - 60),
        )
        assertEquals(
            Catchup.ProgrammeState.TOO_OLD,
            Catchup.programmeState(item, program, start + 8L * 86_400L),
        )
        assertEquals(
            Catchup.ProgrammeState.NO_ARCHIVE,
            Catchup.programmeState(
                item.copy(tvArchive = false), program, now,
            ),
        )
    }

    @Test
    fun nowNextAndDayGrouping() {
        val past = EpgProgram("Past", "", start - 7200, start - 3600)
        val future = EpgProgram("Future", "", end + 3600, end + 7200)
        val programs = listOf(future, program, past)
        assertEquals(program, Catchup.nowProgramme(programs, start + 60))
        assertEquals(future, Catchup.nextProgramme(programs, start + 60))

        val grouped = Catchup.groupByDay(programs, now, 7, utc)
        // Past is 2024-12-31, programme+future are 2025-01-01 (UTC).
        assertEquals(2, grouped.size)
        assertEquals(listOf(past), grouped[0].second)
        assertEquals(listOf(program, future), grouped[1].second)

        // A 1-day archive keeps only today.
        val todayOnly = Catchup.groupByDay(programs, now, 1, utc)
        assertEquals(1, todayOnly.size)
        assertEquals(listOf(program, future), todayOnly[0].second)
    }

    @Test
    fun xtreamStartOverDuration() {
        // Past: full hour.
        assertEquals(60, Catchup.xtreamDurationMinutes(program, now))
        // On air, 10 minutes in: elapsed + 15m tail.
        assertEquals(
            25,
            Catchup.xtreamDurationMinutes(program, start + 600),
        )
        // On air, 50 minutes in: capped at full length.
        assertEquals(
            60,
            Catchup.xtreamDurationMinutes(program, start + 3000),
        )
    }

    @Test
    fun canBuildUrlRules() {
        assertTrue(Catchup.canBuildUrl(archiveItem(type = "shift")))
        assertTrue(Catchup.canBuildUrl(archiveItem()))
        assertFalse(Catchup.canBuildUrl(archiveItem(type = "none")))
        assertFalse(
            Catchup.canBuildUrl(archiveItem().copy(tvArchive = false))
        )
        // Xtream item (no direct URL): panel timeshift.
        assertTrue(Catchup.canBuildUrl(archiveItem(directUrl = "")))
    }

    // ---- M3U catch-up URLs ----

    @Test
    fun m3uDefaultTemplate() {
        val item = archiveItem(
            type = "default",
            source = "http://host/archive/{utc}-{duration}.m3u8",
        )
        assertEquals(
            "http://host/archive/$start-3600.m3u8",
            Catchup.m3uUrl(item, program, now, utc),
        )
    }

    @Test
    fun m3uAppendAndShift() {
        val append = archiveItem(
            type = "append",
            source = "?start={utc}&end={utcend}&now={lutc}",
        )
        assertEquals(
            "http://host/live/u/p/7.ts?start=$start&end=$end&now=$now",
            Catchup.m3uUrl(append, program, now, utc),
        )
        val shift = archiveItem(type = "shift")
        assertEquals(
            "http://host/live/u/p/7.ts?utc=$start&lutc=$now",
            Catchup.m3uUrl(shift, program, now, utc),
        )
        // Archive days only, no mode: shift fallback.
        assertEquals(
            "http://host/live/u/p/7.ts?utc=$start&lutc=$now",
            Catchup.m3uUrl(archiveItem(), program, now, utc),
        )
        // Existing query string gets & not a second ?.
        val token = archiveItem(
            type = "shift",
            directUrl = "http://host/live/u/p/7.ts?token=abc",
        )
        assertEquals(
            "http://host/live/u/p/7.ts?token=abc&utc=$start&lutc=$now",
            Catchup.m3uUrl(token, program, now, utc),
        )
    }

    @Test
    fun m3uFlussonicModes() {
        val hls = archiveItem(
            type = "flussonic-hls",
            directUrl = "http://host/ch/index.m3u8?token=abc",
        )
        assertEquals(
            "http://host/ch/archive-$start-3600.m3u8?token=abc",
            Catchup.m3uUrl(hls, program, now, utc),
        )
        val ts = archiveItem(
            type = "flussonic-ts",
            directUrl = "http://host/ch/video.ts",
        )
        assertEquals(
            "http://host/ch/timeshift_abs-$start.ts",
            Catchup.m3uUrl(ts, program, now, utc),
        )
        val dash = archiveItem(
            type = "flussonic-dash",
            directUrl = "http://host/ch/manifest.mpd",
        )
        assertEquals(
            "http://host/ch/archive-$start-3600.mpd",
            Catchup.m3uUrl(dash, program, now, utc),
        )
        val fs = archiveItem(
            type = "fs",
            directUrl = "http://host/ch/video.ts",
        )
        assertEquals(
            "http://host/ch/timeshift_abs-$start.ts",
            Catchup.m3uUrl(fs, program, now, utc),
        )
    }

    @Test
    fun m3uXcDerivesTimeshift() {
        val xc = archiveItem(type = "xc")
        assertEquals(
            "http://host/timeshift/u/p/60/2025-01-01:00-00/7.ts",
            Catchup.m3uUrl(xc, program, now, utc),
        )
        val bare = archiveItem(
            type = "xc",
            directUrl = "http://host:8080/u/p/7.m3u8",
        )
        assertEquals(
            "http://host:8080/timeshift/u/p/60/2025-01-01:00-00/7.ts",
            Catchup.m3uUrl(bare, program, now, utc),
        )
    }

    @Test
    fun m3uTemplateVariables() {
        val item = archiveItem(
            type = "default",
            source = "http://host/a/\${start}-\${end}-\${now}-" +
                "{duration:60}-{offset}-{Y}{m}{d}{H}{M}{S}-" +
                "{utc:YmdHMS}.ts",
        )
        assertEquals(
            "http://host/a/$start-$end-$now-60-${now - start}-" +
                "20250101000000-20250101000000.ts",
            Catchup.m3uUrl(item, program, now, utc),
        )
    }

    @Test
    fun m3uCorrectionShiftsProgrammeTimes() {
        val item = archiveItem(type = "shift", correction = 1.0)
        assertEquals(
            "http://host/live/u/p/7.ts?utc=${start - 3600}&lutc=$now",
            Catchup.m3uUrl(item, program, now, utc),
        )
    }

    @Test
    fun m3uNoneAndNoArchiveReturnNull() {
        assertNull(
            Catchup.m3uUrl(archiveItem(type = "none"), program, now, utc)
        )
        assertNull(
            Catchup.m3uUrl(
                archiveItem(type = "shift").copy(tvArchive = false),
                program, now, utc,
            )
        )
    }

    // ---- M3U playlist catch-up parsing ----

    @Test
    fun m3uPlaylistCatchupParsing() {
        val playlist = """
            #EXTM3U catchup="shift" catchup-days="3"
            #EXTINF:-1 tvg-id="a" group-title="News",Channel A
            http://host/a.ts
            #EXTINF:-1 tvg-id="b" catchup-type="default" catchup-source="http://host/arch/{utc}.ts" catchup-days="5" group-title="News",Channel B
            http://host/b.ts
            #EXTINF:-1 tvg-id="c" catchup="none" group-title="News",Channel C
            http://host/c.ts
            #EXTINF:-1 tvg-id="d" catchup="append" catchup-source="?s={utc}" group-title="News",Channel D
            http://host/d.ts
        """.trimIndent()
        val live = XtreamApi("test").parseM3u(playlist).live
        assertEquals(4, live.size)
        val byName = live.associateBy { it.name }

        val a = byName.getValue("Channel A")
        assertTrue(a.tvArchive)
        assertEquals("shift", a.catchupType)
        assertEquals(3, a.archiveDurationDays)

        val b = byName.getValue("Channel B")
        assertTrue(b.tvArchive)
        assertEquals("default", b.catchupType)
        assertEquals("http://host/arch/{utc}.ts", b.catchupSource)
        assertEquals(5, b.archiveDurationDays)

        val c = byName.getValue("Channel C")
        assertFalse(c.tvArchive)
        assertEquals("", c.catchupType)
        assertEquals("", c.catchupSource)

        val d = byName.getValue("Channel D")
        assertTrue(d.tvArchive)
        assertEquals("append", d.catchupType)
        // Type declared, no days anywhere: 7-day default.
        assertEquals(7, d.archiveDurationDays)
    }

    // ---- XMLTV past programmes ----

    private fun xmltv(): List<String> = listOf(
        "<tv>",
        "<programme start=\"20241231220000 +0000\" " +
            "stop=\"20241231230000 +0000\" channel=\"a\">" +
            "<title>Past Show</title></programme>",
        "<programme start=\"20250101000000 +0000\" " +
            "stop=\"20250101010000 +0000\" channel=\"a\">" +
            "<title>Now Show</title></programme>",
        "<programme start=\"20250101020000 +0000\" " +
            "stop=\"20250101030000 +0000\" channel=\"b\">" +
            "<title>Other Channel</title></programme>",
        "</tv>",
    )

    @Test
    fun xmltvPastOnlyWhenRequested() {
        val upcoming = M3uEpg.parseProgrammes(
            xmltv().asSequence(), "a",
            includePast = false, nowEpochSec = start + 1800,
        )
        assertEquals(listOf("Now Show"), upcoming.map { it.title })

        val withPast = M3uEpg.parseProgrammes(
            xmltv().asSequence(), "a",
            includePast = true, nowEpochSec = start + 1800,
        )
        assertEquals(
            listOf("Past Show", "Now Show"),
            withPast.map { it.title },
        )
    }

    @Test
    fun xmltvWholeGuideWindowAndGrouping() {
        val guide = M3uEpg.parseGuide(
            xmltv().asSequence(),
            fromEpochSec = start - 3600,
            toEpochSec = start + 7200,
        )
        assertEquals(listOf("Now Show"), guide["a"]?.map { it.title })
        assertEquals(
            listOf("Other Channel"), guide["b"]?.map { it.title },
        )
    }

    // ---- DLNA DIDL subtitle sidecar ----

    @Test
    fun didlWithoutSubtitleHasNoCaptionMetadata() {
        val didl = Dlna.didlMetadata(
            url = "http://192.168.1.5:8080/v/token/movie.mkv",
            ext = "mkv",
            title = "Movie",
            posterUrl = "",
        )
        assertFalse(didl.contains("CaptionInfo"))
        assertFalse(didl.contains("xmlns:sec"))
        assertFalse(didl.contains("text/srt"))
    }

    @Test
    fun didlWithSubtitleHasSamsungCaptionInfoEx() {
        val subtitle = "http://192.168.1.5:8080/s/token/subtitle.srt"
        val didl = Dlna.didlMetadata(
            url = "http://192.168.1.5:8080/v/token/movie.mkv",
            ext = "mkv",
            title = "Movie & Co",
            posterUrl = "",
            subtitleUrl = subtitle,
        )
        assertTrue(didl.contains("xmlns:sec=\"http://www.sec.co.kr/\""))
        assertTrue(
            didl.contains(
                "<sec:CaptionInfoEx sec:type=\"srt\">$subtitle" +
                    "</sec:CaptionInfoEx>"
            )
        )
        assertTrue(
            didl.contains("<sec:CaptionInfo>$subtitle</sec:CaptionInfo>")
        )
        assertTrue(
            didl.contains(
                "<res protocolInfo=\"http-get:*:text/srt:*\">" +
                    "$subtitle</res>"
            )
        )
        assertTrue(didl.contains("Movie &amp; Co"))
    }

    // ---- subtitle conversion ----

    @Test
    fun srtPassthroughWithDelay() {
        val srt = "1\n00:00:01,000 --> 00:00:03,000\nHello\n"
        val out = SubtitleSearch.toSrt(
            srt.toByteArray(Charsets.UTF_8), "srt", delayMs = 500,
        )
        assertTrue(out.contains("00:00:01,500 --> 00:00:03,500"))
        assertTrue(out.contains("Hello"))
    }

    @Test
    fun vttConvertsToSrt() {
        val vtt = "WEBVTT\n\n00:00:01.000 --> 00:00:03.000\n" +
            "<i>مرحبا</i>\n"
        val out = SubtitleSearch.toSrt(
            vtt.toByteArray(Charsets.UTF_8), "vtt",
        )
        assertTrue(out.contains("00:00:01,000 --> 00:00:03,000"))
        assertTrue(out.contains("مرحبا"))
        assertFalse(out.contains("<i>"))
        assertTrue(SubtitleSearch.isArabic("", out))
    }

    @Test
    fun assConvertsToSrt() {
        val ass = "[Events]\n" +
            "Dialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,," +
            "{\\an8}مرحبا, بالعالم\\Nسطر ثانٍ\n"
        val out = SubtitleSearch.toSrt(
            ass.toByteArray(Charsets.UTF_8), "ass",
        )
        assertTrue(out.contains("00:00:01,000 --> 00:00:03,000"))
        assertTrue(out.contains("مرحبا, بالعالم"))
        assertTrue(out.contains("سطر ثانٍ"))
        assertFalse(out.contains("{\\an8}"))
    }

    @Test
    fun arabicCp1256DecodesAndDetects() {
        // "مرحبا" in Windows-1256.
        val arabic = "مرحبا".toByteArray(charset("windows-1256"))
        val srtBytes = "1\n00:00:01,000 --> 00:00:03,000\n"
            .toByteArray(Charsets.US_ASCII) + arabic +
            "\n".toByteArray(Charsets.US_ASCII)
        val out = SubtitleSearch.toSrt(srtBytes, "srt")
        assertTrue(out.contains("مرحبا"))
        assertTrue(SubtitleSearch.isArabic("ar", ""))
        assertTrue(SubtitleSearch.isArabic("ara", ""))
        assertFalse(SubtitleSearch.isArabic("en", "Hello world"))
    }

    @Test
    fun invalidSubtitleReturnsEmpty() {
        assertEquals(
            "",
            SubtitleSearch.toSrt(
                "not a subtitle".toByteArray(Charsets.UTF_8), "srt",
            ),
        )
    }
}

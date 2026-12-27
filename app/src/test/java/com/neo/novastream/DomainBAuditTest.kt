package com.neo.novastream

import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.PublicHostGuard
import com.neo.novastream.data.SubtitleSearch
import com.neo.novastream.data.TrailerCandidate
import com.neo.novastream.data.TrailerSearch
import com.neo.novastream.ui.L10n
import com.neo.novastream.ui.NovaColors
import com.neo.novastream.ui.NovaToast
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Domain B remaining audit fixes: audit1 #11/#41-45,
 * audit2 #33/#34/#40/#44/#45. Pure-logic pins; TalkBack /
 * visual items are source-guarded in the preflight notes.
 */
class DomainBAuditTest {

    // ---- PublicHostGuard (subtitle/trailer SSRF) ----

    @Test fun publicHostLiteralRejectsLanSpellings() {
        assertTrue(
            PublicHostGuard.isPublicHttpsUrlLiteral(
                "https://cdn.example.com/a.srt",
            ),
        )
        assertTrue(
            PublicHostGuard.isPublicHttpsUrlLiteral(
                "https://8.8.8.8/a.srt",
            ),
        )
        for (url in listOf(
            "https://192.168.1.1/a.srt",
            "https://127.0.0.1/a.srt",
            "https://2130706433/a.srt",
            "https://0x7f000001/a.srt",
            "https://0177.0.0.1/a.srt",
            "https://[::1]/a.srt",
            "https://[::ffff:127.0.0.1]/a.srt",
            "https://localhost/a.srt",
            "https://router.local/a.srt",
            "http://cdn.example.com/a.srt",
            "https://user@cdn.example.com/a.srt",
            "https://cdn.example.com:8443/a.srt",
        )) {
            assertFalse(url, PublicHostGuard
                .isPublicHttpsUrlLiteral(url))
        }
    }

    @Test fun publicHostDnsRejectsPrivateAnswers() {
        val privateAnswer = { _: String ->
            listOf(byteArrayOf(192.toByte(), 168.toByte(), 1, 5))
        }
        val publicAnswer = { _: String ->
            listOf(byteArrayOf(93, 184.toByte(), 216.toByte(), 34))
        }
        assertFalse(
            PublicHostGuard.isPublicHttpsUrl(
                "https://evil.example/a.srt", privateAnswer,
            ),
        )
        assertTrue(
            PublicHostGuard.isPublicHttpsUrl(
                "https://cdn.example.com/a.srt", publicAnswer,
            ),
        )
        assertFalse(
            PublicHostGuard.isPublicHttpsUrl(
                "https://cdn.example.com/a.srt",
            ) { emptyList() },
        )
    }

    // ---- Subtitles (audit2 #33) ----

    @Test fun subtitleBareHashIsNotHashMatchAndLanDropped() {
        val json = """
            {"subtitles":{"items":[
              {"id":1,"language":"ar","format":"srt",
               "release_name":"Dune.2021","bytes":100,
               "hash":"abc123",
               "download_url":"https://example.com/a.srt"},
              {"id":2,"language":"ar","format":"srt",
               "release_name":"Dune.2021","bytes":100,
               "hash_match":true,
               "download_url":"https://example.com/b.srt"},
              {"id":3,"language":"ar","format":"srt",
               "release_name":"Dune.2021","bytes":100,
               "download_url":"https://192.168.0.9/c.srt"}
            ]}}
        """.trimIndent()
        val results = SubtitleSearch.parseResults(json)
        assertEquals(2, results.size)
        assertEquals("2", results.first().id)
        assertTrue(results.first().hashMatch)
        assertFalse(results.last().hashMatch)
    }

    @Test fun subtitleEpisodeTagNormalizesPadding() {
        assertEquals(1 to 2, SubtitleSearch.episodeTag("Show.S1E2.720p"))
        assertEquals(1 to 2, SubtitleSearch.episodeTag("Show.S01E02"))
        assertEquals(1 to 2, SubtitleSearch.episodeTag("Show.1x02.HDTV"))
        fun result(id: String, release: String) =
            SubtitleSearch.Result(
                id = id, language = "ar", format = "srt",
                releaseName = release, hearingImpaired = false,
                aiGenerated = false,
                downloadUrl = "https://example.com/$id.srt",
            )
        val ranked = SubtitleSearch.rankResults(
            listOf(
                result("wrong", "Breaking.Bad.S01E03"),
                result("unpadded", "Breaking.Bad.S1E2"),
            ),
            title = "Breaking Bad", season = 1, episode = 2,
        )
        assertEquals("unpadded", ranked.first().id)
    }

    @Test fun subtitleShiftOnlyTimingLinesAndFractionDigits() {
        val srt = "1\n00:00:01,05 --> 00:00:02,5\n" +
            "It is 12:00:01,500 now\n"
        val shifted = SubtitleSearch.shiftTimestamps(srt, 1_000L)
        // .05 = 50ms, .5 = 500ms; dialogue time untouched.
        assertTrue(shifted.contains("00:00:02,050 --> 00:00:03,500"))
        assertTrue(shifted.contains("It is 12:00:01,500 now"))
        // VTT short form MM:SS.mmm shifts too.
        val vtt = "00:01.05 --> 00:02.500\nHello\n"
        assertTrue(
            SubtitleSearch.shiftTimestamps(vtt, 500L)
                .contains("00:00:01.550 --> 00:00:03.000"),
        )
    }

    @Test fun subtitleAssDelayShiftsDialogueOnly() {
        val ass = "[Events]\n" +
            "Dialogue: 0,0:00:01.05,0:00:02.50,Default,,0,0,0,,Hi, there\n" +
            "Comment: 0,0:00:01.00,0:00:02.00,Default,,0,0,0,,Note\n"
        val shifted = SubtitleSearch.shiftAssTimestamps(ass, 1_000L)
        assertTrue(shifted.contains("Dialogue: 0, 0:00:02.05, 0:00:03.50"))
        assertTrue(shifted.contains("Hi, there"))
        assertTrue(shifted.contains("Comment: 0,0:00:01.00"))
    }

    @Test fun subtitleDecodeUtf16NotCp1256Garbage() {
        val text = "1\n00:00:01,000 --> 00:00:02,000\nHello\n"
        val leBom = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            text.toByteArray(Charsets.UTF_16LE)
        assertEquals(text, SubtitleSearch.decodeSubtitle(leBom))
        val leBare = text.repeat(4).toByteArray(Charsets.UTF_16LE)
        assertEquals(
            text.repeat(4), SubtitleSearch.decodeSubtitle(leBare),
        )
    }

    // ---- Trailers (audit2 #34) ----

    @Test fun trailerMuxedOutside480To720Dropped() {
        val body = """
            {"dashUrl":"https://example.com/dash",
             "formatStreams":[
               {"type":"video/mp4","qualityLabel":"144p",
                "resolution":"256x144",
                "url":"https://example.com/v144"},
               {"type":"video/mp4","qualityLabel":"1080p",
                "resolution":"1920x1080",
                "url":"https://example.com/v1080"}
             ]}
        """.trimIndent()
        val attempts = TrailerSearch.parseInvidiousStream(body)
        assertTrue(attempts.none { it.height in listOf(144, 1080) })
        assertTrue(attempts.all { it.height == 0 || it.height in 480..720 })
    }

    @Test fun trailerLanStreamUrlDropped() {
        val body = """
            {"formatStreams":[
               {"type":"video/mp4","qualityLabel":"720p",
                "resolution":"1280x720",
                "url":"https://192.168.1.20/v720"}
             ]}
        """.trimIndent()
        assertTrue(TrailerSearch.parseInvidiousStream(body).isEmpty())
    }

    @Test fun trailerRankingSpoofGuards() {
        val ranked = TrailerSearch.rankTrailers(
            listOf(
                TrailerCandidate(
                    "aaaaaaaaaaa",
                    "Dune Official Trailer 2024",
                    "Warner Bros. Pictures", 140,
                ),
                TrailerCandidate(
                    "bbbbbbbbbbb",
                    "Dune Official Trailer 12024",
                    "Marvel Fan Reactions", 140,
                ),
                TrailerCandidate(
                    "ccccccccccc",
                    "Dune Unofficial Trailer 2024",
                    "Warner Bros. Pictures", 140,
                ),
            ),
            title = "Dune", year = 2024,
        )
        assertEquals("aaaaaaaaaaa", ranked.first().videoId)
        assertTrue(ranked.none { it.videoId == "ccccccccccc" })
    }

    // ---- Arabic sort + L10n (audit2 #44) ----

    @Test fun arabicNameSortKeyFoldsHamzaForms() {
        val names = listOf("بدر", "إسلام", "احمد", "آية", "أسد")
        val sorted = names.sortedBy { CatalogQuery.nameSortKey(it) }
        // All ا-forms group together before ب.
        assertEquals("بدر", sorted.last())
        assertEquals(
            CatalogQuery.nameSortKey("أحمد"),
            CatalogQuery.nameSortKey("احمد"),
        )
        assertEquals(
            "nfl", CatalogQuery.nameSortKey("---•★| NFL"),
        )
    }

    @Test fun l10nNoDuplicateKeysAndMissedUpdatesTemplate() {
        val source = listOf(
            File("../ui/src/main/java/com/neo/novastream/ui/L10n.kt"),
            File("ui/src/main/java/com/neo/novastream/ui/L10n.kt"),
        ).firstOrNull { it.exists() }?.readText()
        if (source != null) {
            val keys = Regex("""^\s*"((?:[^"\\]|\\.)*)"\s+to\s""",
                RegexOption.MULTILINE)
                .findAll(source).map { it.groupValues[1] }.toList()
            assertEquals(
                "duplicate L10n keys",
                keys.size, keys.toSet().size,
            )
        }
        val wasArabic = L10n.arabic
        try {
            L10n.arabic = true
            assertTrue(
                L10n.t("Includes 3 updates you missed")
                    .contains("تحديثات"),
            )
            assertEquals("اليوم", L10n.t("Today"))
            assertTrue(
                L10n.t("Move Home up").contains("لأعلى"),
            )
        } finally {
            L10n.arabic = wasArabic
        }
    }

    // ---- Contrast + toast (audit1 #44, audit2 #45) ----

    @Test fun contrastSafeStopsReachWhite45() {
        fun luminance(color: androidx.compose.ui.graphics.Color): Double {
            fun channel(c: Float): Double =
                if (c <= 0.03928f) c / 12.92
                else Math.pow((c + 0.055) / 1.055, 2.4)
            return 0.2126 * channel(color.red) +
                0.7152 * channel(color.green) +
                0.0722 * channel(color.blue)
        }
        for (stop in NovaColors.accentColorsContrastSafe) {
            val ratio = 1.05 / (luminance(stop) + 0.05)
            assertTrue("ratio $ratio", ratio >= 4.5)
        }
        // Raw cyan is the failing case the token fixes.
        val cyan = androidx.compose.ui.graphics.Color(0xFF22D3EE)
        val safe = NovaColors.contrastSafeForWhite(cyan)
        assertTrue(1.05 / (luminance(safe) + 0.05) >= 4.5)
    }

    @Test fun toastErrorDetection() {
        assertTrue(NovaToast.isErrorMessage("Download failed"))
        assertTrue(NovaToast.isErrorMessage("فشل التنزيل"))
        assertFalse(NovaToast.isErrorMessage("Added to My List"))
        assertFalse(NovaToast.isErrorMessage("تمت الإضافة"))
    }
}

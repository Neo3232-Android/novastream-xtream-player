package com.neo.novastream

import com.neo.novastream.data.AppLog
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.Diagnostics
import com.neo.novastream.data.StreamItem
import com.neo.novastream.player.PlayerSession
import com.neo.novastream.ui.redactCastDiagnostics
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.2.226 items 6/7/10 (scoped slice): Arabic titleKey/search
 * folds, diagnostics/AppLog adversarial redaction + opt-in, and
 * the pure subtitle resolver. RTL physical-LTR seek/slider is
 * Compose layout (forced LayoutDirection.Ltr in NovaSeekBar,
 * NovaSlider, cast sliders, live-edge fill) — not unit-testable
 * here; it needs Mohammed's GT 6 / Arabic-locale verdict.
 */
class V226ArabicRtlDiagnosticsTest {

    @After fun tearDown() {
        Diagnostics.clearForTest()
        AppLog.setEnabledForTest(false)
    }

    private fun item(id: Int, name: String) =
        StreamItem(id = id.toString(), name = name, type = ContentType.VOD, rating = 7.0)

    // ---- Arabic titleKey / search folds ----

    @Test fun harakatTatweelAndBidiMarksFold() {
        // Fully vocalised + tatweel + RLM spellings share one key.
        assertEquals(
            CatalogQuery.titleKey("المدرسة"),
            CatalogQuery.titleKey("الْمَدْرَسَةُ"),
        )
        assertEquals(
            CatalogQuery.titleKey("المدرسة"),
            CatalogQuery.titleKey("المدرســـة\u200F"),
        )
        assertEquals(
            CatalogQuery.titleKey("سارة"),
            CatalogQuery.titleKey("سَارَة"),
        )
    }

    @Test fun tehHehAndAlefMaksuraVariantsShareKey() {
        assertEquals(
            CatalogQuery.titleKey("المدرسة الكبيرة"),
            CatalogQuery.titleKey("المدرسه الكبيره"),
        )
        // Short tokens: no fuzzy tier could save على/علي (len 3).
        assertEquals(
            CatalogQuery.titleKey("على"),
            CatalogQuery.titleKey("علي"),
        )
        assertEquals(
            CatalogQuery.titleKey("موسى"),
            CatalogQuery.titleKey("موسي"),
        )
    }

    @Test fun hamzaAndPersianLetterVariantsFold() {
        assertEquals(
            CatalogQuery.titleKey("الأبطال"),
            CatalogQuery.titleKey("الابطال"),
        )
        assertEquals(
            CatalogQuery.titleKey("إثارة"),
            CatalogQuery.titleKey("اثاره"),
        )
        assertEquals(
            CatalogQuery.titleKey("رئيس"),
            CatalogQuery.titleKey("رييس"),
        )
        assertEquals(
            CatalogQuery.titleKey("مؤمن"),
            CatalogQuery.titleKey("مومن"),
        )
        // Farsi yeh / keheh spellings.
        assertEquals(
            CatalogQuery.titleKey("علي كريم"),
            CatalogQuery.titleKey("عل\u06CC \u06A9ريم"),
        )
    }

    @Test fun arabicDigitsFoldToAscii() {
        assertEquals(
            CatalogQuery.titleKey("الجزء 2"),
            CatalogQuery.titleKey("الجزء ٢"),
        )
        assertEquals(
            CatalogQuery.titleKey("الجزء 12"),
            CatalogQuery.titleKey("الجزء ۱۲"),
        )
        assertTrue(CatalogQuery.searchTokens("الموسم ٣").contains("3"))
    }

    @Test fun dictionaryNamesSurviveFoldFromEitherSpelling() {
        // ة->ه fold must not break Arabic query -> Latin cast name.
        assertEquals("sara", CatalogQuery.titleKey("سارة"))
        assertEquals("sara", CatalogQuery.titleKey("ساره"))
        assertEquals("mona", CatalogQuery.titleKey("منى"))
        assertEquals("mona", CatalogQuery.titleKey("مني"))
        assertEquals("fatma", CatalogQuery.titleKey("فاطمه"))
    }

    @Test fun alPrefixSearchMatchesBareTitle() {
        val catalog = listOf(
            item(1, "الشمس"),
            item(2, "القمر"),
            item(3, "Breaking Bad"),
        )
        fun top(query: String) = CatalogQuery.smartSearch(
            catalog, query, hideAdult = false,
        ).firstOrNull()?.id
        assertEquals("1", top("شمس"))
        assertEquals("1", top("الشمس"))
        assertEquals("2", top("قمر"))
        // Variant tier on the transliterated tokens actually used.
        assertNotNull(CatalogQuery.tokenMatchScore("shms", "alshms"))
        assertNotNull(CatalogQuery.tokenMatchScore("alshms", "shms"))
        assertEquals(
            CatalogQuery.arabicVariantKey("الشمس"),
            CatalogQuery.arabicVariantKey("شمس"),
        )
    }

    @Test fun arabicSearchEndToEndVariants() {
        val catalog = listOf(
            item(1, "المدرسة الكبيرة ٢"),
            item(2, "على الطريق"),
            item(3, "The Avengers"),
        )
        fun top(query: String) = CatalogQuery.smartSearch(
            catalog, query, hideAdult = false,
        ).firstOrNull()?.id
        assertEquals("1", top("المدرسه الكبيره 2"))
        assertEquals("1", top("الْمَدْرَسَة"))
        assertEquals("2", top("علي الطريق"))
        assertNull(CatalogQuery.smartMatchScore("zzzzqqqq", "المدرسة"))
    }

    @Test fun genreArabicVariantsFold() {
        assertEquals("thriller", CatalogQuery.normalizeGenre("إثاره"))
        assertEquals("thriller", CatalogQuery.normalizeGenre("اثارة"))
        assertEquals("family", CatalogQuery.normalizeGenre("اطفال"))
        assertEquals("family", CatalogQuery.normalizeGenre("عائلى"))
        assertTrue(
            CatalogQuery.genreKeysInText("أكشن | إثاره").contains("thriller"),
        )
    }

    // ---- AppLog adversarial redaction ----

    @Test fun redactJsonQuotedAndEncodedCredentials() {
        val json = AppLog.redact(
            """{"username":"bob99","password":"hunter2secret","host":"panel.example.top"}""",
        )
        assertFalse(json.contains("bob99"))
        assertFalse(json.contains("hunter2secret"))
        assertFalse(json.contains("example.top"))
        val encoded = AppLog.redact("player_api.php?username%3Dbob99&password%3Dhunter2secret")
        assertFalse(encoded.contains("bob99"))
        assertFalse(encoded.contains("hunter2secret"))
        val spaced = AppLog.redact("""password="my secret phrase" done""")
        assertFalse(spaced.contains("secret phrase"))
    }

    @Test fun redactUrlsHostsAndXtreamPaths() {
        val cases = listOf(
            "fail http://panel.example.top:8080/live/bob99/hunter2/123.ts end",
            "fail //panel.example.top/live/bob99/hunter2/123.ts end",
            "fail panel.example.top:8080/movie/bob99/hunter2/9.mkv end",
            "fail 192.168.1.10:8080/series/bob99/hunter2 end",
            "fail [2001:db8::1]:8080/live/bob99/hunter2/1.ts end",
            "fail bob99:hunter2@panel.example.top end",
        )
        for (raw in cases) {
            val out = AppLog.redact(raw)
            assertFalse(raw, out.contains("bob99"))
            assertFalse(raw, out.contains("hunter2"))
            assertFalse(raw, out.contains("example.top"))
            assertFalse(raw, out.contains("192.168"))
            assertFalse(raw, out.contains("2001:db8"))
        }
    }

    @Test fun redactAuthCookiesTokensAndCodes() {
        val out = AppLog.redact(
            "Authorization: Bearer abcDEF123456.ghiJKL789 " +
                "Cookie: session=zzz999; other=yyy888\n" +
                "jwt eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxIn0.signaturepart " +
                "pairing code ZXCV1234 pin 9876",
        )
        for (secret in listOf(
            "abcDEF123456", "zzz999", "yyy888",
            "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9", "ZXCV1234", "9876",
        )) {
            assertFalse(secret, out.contains(secret))
        }
    }

    @Test fun redactEmailTitleAndQueryValues() {
        val out = AppLog.redact(
            "user mohammed.test+tag@example.com title=Avengers Doomsday, " +
                "query=breaking bad secrets",
        )
        assertFalse(out.contains("mohammed.test"))
        assertFalse(out.contains("Avengers"))
        assertFalse(out.contains("Doomsday"))
        assertFalse(out.contains("breaking"))
    }

    // ---- Diagnostics opt-in behaviour ----

    @Test fun diagnosticsOffByDefaultRecordsNothing() {
        Diagnostics.clearForTest()
        assertFalse(Diagnostics.enabled)
        Diagnostics.record("W", "player", "first_frame durationMs=120")
        Diagnostics.event("first_frame", durationMs = 120)
        assertTrue(Diagnostics.snapshot().isEmpty())
        val text = Diagnostics.snapshotText()
        assertTrue(text.contains("enabled=false"))
        assertFalse(text.contains("first_frame"))
        assertFalse(text.contains("previousCrash"))
    }

    @Test fun diagnosticsOptInRecordsRedactedOnly() {
        Diagnostics.clearForTest()
        Diagnostics.setEnabled(true)
        Diagnostics.record(
            "W", "player",
            "failed http://panel.example.top/live/bob99/hunter2/1.ts " +
                "password=hunter2 title=Avengers Doomsday",
        )
        Diagnostics.event("first_frame", durationMs = 120)
        val text = Diagnostics.snapshotText()
        assertTrue(text.contains("enabled=true"))
        assertTrue(text.contains("first_frame"))
        for (secret in listOf("bob99", "hunter2", "example.top", "Avengers")) {
            assertFalse(secret, text.contains(secret))
        }
        // Opting out clears the ring immediately.
        Diagnostics.setEnabled(false)
        assertTrue(Diagnostics.snapshot().isEmpty())
        assertFalse(Diagnostics.snapshotText().contains("first_frame"))
    }

    @Test fun diagnosticsEventCodeCannotCarryFreeText() {
        Diagnostics.clearForTest()
        Diagnostics.setEnabled(true)
        Diagnostics.event("Avengers Doomsday title", count = 2)
        val text = Diagnostics.snapshotText()
        assertFalse(text.contains("Avengers"))
        assertFalse(text.contains("Doomsday"))
        assertTrue(Diagnostics.snapshot().all { !it.message.contains("Avengers") })
        // Level/tag injection cannot forge snapshot lines.
        Diagnostics.record("\nE", "tag\nwith lines", "code_ok")
        val lines = Diagnostics.snapshotText().lines()
        assertTrue(lines.none { it.startsWith("E/") && it.contains("forged") })
        assertTrue(Diagnostics.snapshot().all { it.level in listOf("D", "I", "W", "E") })
        assertTrue(Diagnostics.snapshot().all { !it.tag.contains("\n") })
    }

    // ---- Subtitle resolver (pure, no PlayerSession edit) ----

    @Test fun subtitleDefaultIsArabicThenPreferredThenSession() {
        assertEquals("ar", PlayerSession.effectiveSubtitleLanguage("", ""))
        assertEquals("en", PlayerSession.effectiveSubtitleLanguage("", "en"))
        assertEquals("fr", PlayerSession.effectiveSubtitleLanguage("fr", "en"))
        assertEquals("ar", PlayerSession.effectiveSubtitleLanguage("  ", ""))
    }

    @Test fun subtitleTrackMatchingPrimarySubtagAndIso3() {
        val tracks = listOf<String?>(null, "und", "eng", "ara", "es-ES")
        assertEquals(3, PlayerSession.matchTrackLanguage(tracks, "ar"))
        assertEquals(3, PlayerSession.matchTrackLanguage(tracks, "AR-eg"))
        assertEquals(2, PlayerSession.matchTrackLanguage(tracks, "en-US"))
        assertEquals(4, PlayerSession.matchTrackLanguage(tracks, "spa"))
        assertEquals(-1, PlayerSession.matchTrackLanguage(tracks, "fr"))
        assertEquals(-1, PlayerSession.matchTrackLanguage(tracks, ""))
        assertEquals(-1, PlayerSession.matchTrackLanguage(tracks, "und"))
        assertEquals("ar", PlayerSession.primarySubtag("ara"))
        assertEquals("en", PlayerSession.primarySubtag("ENG"))
    }

    // ---- Approved local-only report (frame stats + cast) ----

    @Test fun frameStatsAreOptInBoundedAndCountJank() {
        Diagnostics.clearForTest()
        // Off: nothing is recorded.
        Diagnostics.recordFrame(40)
        assertEquals(0, Diagnostics.frameStats().total)
        Diagnostics.setEnabled(true)
        listOf(8L, 16L, 17L, 33L, -5L).forEach {
            Diagnostics.recordFrame(it)
        }
        val stats = Diagnostics.frameStats()
        assertEquals(4, stats.total)
        assertEquals(2, stats.janky)
        assertEquals(33L, stats.p95Ms)
        assertEquals(listOf(8L, 16L, 17L, 33L), stats.recentMs)
        // Opting out / clearing drops the samples.
        Diagnostics.setEnabled(false)
        assertEquals(0, Diagnostics.frameStats().total)
    }

    @Test fun castDiagnosticsRedactionHidesAddresses() {
        val lines = redactCastDiagnostics(
            "relay http://192.168.1.5:8080/live/user/pass " +
                "failed for user@example.com token=abc123\n" +
                "tv 10.0.0.9:49152 answered",
        )
        val joined = lines.joinToString("\n")
        assertFalse(joined.contains("192.168"))
        assertFalse(joined.contains("10.0.0.9"))
        assertFalse(joined.contains("example.com"))
        assertFalse(joined.contains("abc123"))
        assertTrue(joined.contains("****"))
    }
}

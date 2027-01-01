package com.neo.novastream

import com.neo.novastream.data.AppLog
import com.neo.novastream.data.CanonicalId
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.ImdbRatings
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TmdbRatings
import com.neo.novastream.data.Updater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Audit combined batch: behaviour tests for the highest-risk
 * rating / updater / identity rules. These assert outcomes,
 * not source text, so refactors do not break them and runtime
 * regressions (missing IMDb pill, hostile update URL, wrong
 * identity) fail here first.
 */
class AuditCombinedBehaviorTest {

    private fun item(
        name: String = "Focker In-Law",
        type: ContentType = ContentType.VOD,
        canonicalId: String = "",
        releaseDate: String = "2026-01-01",
        id: String = "1",
    ) = StreamItem(
        id = id,
        name = name,
        type = type,
        canonicalId = canonicalId,
        releaseDate = releaseDate,
    )

    // ---- Ratings: IMDb priority, TMDB backup only ----

    @Test
    fun `imdb wins over tmdb and tmdb backs up only when imdb cannot show`() {
        val title = item()
        val key = ImdbRatings.cacheKey(title)
        val today = 20_000L
        // Both rated: IMDb 6.3 shows, never TMDB 6.9.
        assertEquals(
            6.3,
            ImdbRatings.effectiveRating(
                title,
                mapOf(key to "6.3|tt1234567|Comedy|$today"),
                mapOf(key to "6.9|Comedy|$today"),
            ),
            0.001,
        )
        // IMDb miss: TMDB backup shows so no title is unrated.
        assertEquals(
            6.9,
            ImdbRatings.effectiveRating(
                title,
                mapOf(key to "!$today"),
                mapOf(key to "6.9|Comedy|$today"),
            ),
            0.001,
        )
        // Implausible IMDb (>9.5 low-vote) cannot hide TMDB.
        assertEquals(
            6.9,
            ImdbRatings.effectiveRating(
                title,
                mapOf(key to "10.0|tt1234567|Comedy|$today"),
                mapOf(key to "6.9|Comedy|$today"),
            ),
            0.001,
        )
        // Ambiguous / unknown both sides: no guessed rating.
        assertEquals(
            0.0,
            ImdbRatings.effectiveRating(
                title,
                mapOf(key to "?$today"),
                mapOf(key to "?$today"),
            ),
            0.001,
        )
    }

    @Test
    fun `imdb retry boundaries never strand a rated title`() {
        val today = 20_000L
        // Unknown always resolves.
        assertTrue(ImdbRatings.retryDue(null, null, today))
        // Ambiguous: same day waits, next day retries.
        assertFalse(ImdbRatings.retryDue("?$today", null, today))
        assertTrue(ImdbRatings.retryDue("?${today - 1}", null, today))
        // Plain absent miss: 7 days.
        assertFalse(ImdbRatings.retryDue("!${today - 6}", null, today))
        assertTrue(ImdbRatings.retryDue("!${today - 7}", null, today))
        // Miss but TMDB proves rated: retry after 1 day so
        // IMDb replaces the backup (Focker In-Law case).
        assertFalse(
            ImdbRatings.retryDue(
                "!$today", "6.9|Comedy|$today", today,
            ),
        )
        assertTrue(
            ImdbRatings.retryDue(
                "!${today - 1}", "6.9|Comedy|$today", today,
            ),
        )
        // Miss with matched IMDb id: rating may appear, 1 day.
        assertTrue(
            ImdbRatings.retryDue(
                "!${today - 1}|tt1234567|Comedy", null, today,
            ),
        )
        // Fresh hit waits; stale hit refreshes at 30 days;
        // old hit without genre segment backfills once.
        assertFalse(
            ImdbRatings.retryDue(
                "6.3|tt1234567|Comedy|${today - 29}", null, today,
            ),
        )
        assertTrue(
            ImdbRatings.retryDue(
                "6.3|tt1234567|Comedy|${today - 30}", null, today,
            ),
        )
        assertTrue(ImdbRatings.retryDue("6.3", null, today))
    }

    @Test
    fun `tmdb cache never shows miss ambiguous or implausible`() {
        val title = item()
        val key = TmdbRatings.cacheKey(title)
        assertNull(
            TmdbRatings.ratingFromCache(title, mapOf(key to "!20000")),
        )
        assertNull(
            TmdbRatings.ratingFromCache(title, mapOf(key to "?20000")),
        )
        assertNull(
            TmdbRatings.ratingFromCache(
                title, mapOf(key to "10.0|Comedy|20000"),
            ),
        )
        assertEquals(
            9.5,
            TmdbRatings.ratingFromCache(
                title, mapOf(key to "9.5|Drama|20000"),
            )!!,
            0.001,
        )
        // Genre segment only; resolve-day stamp is not a genre.
        assertEquals(
            listOf("Comedy", "Drama"),
            TmdbRatings.genresFromCacheValue("6.9|Comedy/Drama|20000"),
        )
        assertTrue(TmdbRatings.genresFromCacheValue("!20000").isEmpty())
    }

    // ---- Updater: hostile input can never become an install ----

    @Test
    fun `manifest rejects hostile http digestless and mistagged releases`() {
        fun manifest(
            tag: String = "v1.2.378",
            url: String = "https://github.com/x/Streamora.apk",
            digest: String = "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        ) = """{"releases":[{"version":"1.2.378","tag":"$tag",
            "apkUrl":"$url","apkSize":10,"apkDigest":"$digest"}]}"""
        assertEquals(1, Updater.parseManifest(manifest()).size)
        // http, foreign host, lookalike host, missing digest,
        // Windows-style tag: all refused.
        assertTrue(
            Updater.parseManifest(
                manifest(url = "http://github.com/x/Streamora.apk"),
            ).isEmpty(),
        )
        assertTrue(
            Updater.parseManifest(
                manifest(url = "https://evil.example/Streamora.apk"),
            ).isEmpty(),
        )
        assertTrue(
            Updater.parseManifest(
                manifest(
                    url = "https://github.com.evil.example/Streamora.apk",
                ),
            ).isEmpty(),
        )
        assertTrue(
            Updater.parseManifest(manifest(digest = "")).isEmpty(),
        )
        assertTrue(
            Updater.parseManifest(manifest(tag = "windows-v1.2.378"))
                .isEmpty(),
        )
        // GitHub CDN host is a legitimate asset host.
        assertEquals(
            1,
            Updater.parseManifest(
                manifest(
                    url = "https://objects.githubusercontent.com/x.apk",
                ),
            ).size,
        )
    }

    @Test
    fun `releases reject draft prerelease and foreign apk hosts`() {
        val body = """[
          {"tag_name":"v1.2.378","draft":false,"prerelease":false,
           "assets":[{"name":"Streamora.apk","size":10,
             "digest":"sha256:abc",
             "browser_download_url":"https://github.com/x/Streamora.apk"}]},
          {"tag_name":"v1.2.379","draft":true,"prerelease":false,
           "assets":[{"name":"Streamora.apk","size":10,
             "browser_download_url":"https://github.com/x/Streamora.apk"}]},
          {"tag_name":"v1.2.380","draft":false,"prerelease":true,
           "assets":[{"name":"Streamora.apk","size":10,
             "browser_download_url":"https://github.com/x/Streamora.apk"}]},
          {"tag_name":"v1.2.381","draft":false,"prerelease":false,
           "assets":[{"name":"Streamora.apk","size":10,
             "browser_download_url":"https://evil.example/Streamora.apk"}]}
        ]"""
        assertEquals(
            listOf("1.2.378"),
            Updater.parseReleases(body).map { it.versionName },
        )
    }

    @Test
    fun `updater progress clamps and never moves backwards`() {
        var now = 0L
        val tracker = Updater.ProgressTracker(1000L) { now }
        assertEquals(0, tracker.update(-50L).percent)
        now = 1000L
        assertEquals(50, tracker.update(500L).percent)
        now = 2000L
        // Segment restart reporting fewer bytes: bar holds.
        assertEquals(50, tracker.update(10L).percent)
        now = 3000L
        val done = tracker.update(5000L)
        assertEquals(100, done.percent)
        assertEquals(1f, done.fraction, 0.001f)
    }

    // ---- Identity: wrong kind never becomes this title ----

    @Test
    fun `canonical normalize refuses opposite kind and junk`() {
        assertEquals(
            "imdb:tt0903747",
            CanonicalId.normalize("tt0903747", ContentType.SERIES),
        )
        assertEquals(
            "tmdb:tv:1396",
            CanonicalId.normalize("tmdb:tv:1396", ContentType.SERIES),
        )
        // Movie id on a series is a different title: refused,
        // never re-stamped as the series kind.
        assertEquals(
            "",
            CanonicalId.normalize("tmdb:movie:671", ContentType.SERIES),
        )
        assertEquals(
            "",
            CanonicalId.normalize("tmdb:tv:1396", ContentType.VOD),
        )
        assertEquals("", CanonicalId.normalize("junk", ContentType.VOD))
        assertEquals("", CanonicalId.normalize("", ContentType.VOD))
        assertNull(CanonicalId.validImdbId("tt123?x=1"))
        assertNull(CanonicalId.validImdbId("tt../../etc"))
        assertEquals("tt0903747", CanonicalId.validImdbId(" TT0903747 "))
    }

    @Test
    fun `enrich never copies identity across ambiguous donors`() {
        val target = item(name = "Dune", releaseDate = "2021-10-22", id = "t")
        val donorA = item(
            name = "Dune", releaseDate = "2021-10-22", id = "a",
            canonicalId = "imdb:tt1160419",
        )
        val donorB = item(
            name = "Dune", releaseDate = "2021-10-22", id = "b",
            canonicalId = "imdb:tt0087182",
        )
        // Two distinct donors: ambiguous, target stays unidentified
        // rather than borrowing the wrong film's identity.
        val ambiguous = CanonicalId.enrich(listOf(target, donorA, donorB))
        assertEquals("", ambiguous.first { it.id == "t" }.canonicalId)
        // One donor: enriches.
        val unique = CanonicalId.enrich(listOf(target, donorA))
        assertEquals(
            "imdb:tt1160419",
            unique.first { it.id == "t" }.canonicalId,
        )
        // Different year donor (remake) never enriches.
        val remake = item(
            name = "Dune", releaseDate = "1984-12-14", id = "r",
            canonicalId = "imdb:tt0087182",
        )
        val wrongYear = CanonicalId.enrich(listOf(target, remake))
        assertEquals("", wrongYear.first { it.id == "t" }.canonicalId)
    }

    // ---- Logs: credentials and titles never survive redaction ----

    @Test
    fun `log redaction strips credentials urls tokens and titles`() {
        val raw = "failed http://host.example/live/user1/pass1/9.ts " +
            "password=hunter2 token=abcdef123456 " +
            "Authorization: Bearer abcdef123456 " +
            "title=Focker In-Law user@example.com"
        val safe = AppLog.redact(raw)
        assertFalse(safe.contains("hunter2"))
        assertFalse(safe.contains("pass1"))
        assertFalse(safe.contains("abcdef123456"))
        assertFalse(safe.contains("Focker"))
        assertFalse(safe.contains("user@example.com"))
        assertFalse(safe.contains("host.example"))
    }
}

package com.neo.novastream

import com.neo.novastream.data.ContentType
import com.neo.novastream.data.ImdbRatings
import com.neo.novastream.data.ReleaseInfo
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TmdbRatings
import com.neo.novastream.data.Updater
import com.neo.novastream.player.PlaybackRecovery
import com.neo.novastream.ui.UpdaterFlow
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 6: Player / updater / ratings. Behaviour tests:
 * recovery resume after seek-back-to-zero, single-stream
 * resume Content-Range validation on real bytes, transient
 * update checks keeping a known update, manifest digest/size
 * validation, canonical-ID rating cache keys, TMDB backup
 * 30-day expiry. IMDb priority / TMDB backup and the exact
 * updater flow are unchanged.
 */
class Phase6PlayerUpdaterRatingsTest {

    // ---- Player recovery resume ----

    @Test
    fun recoveryAfterSeekBackToZeroResumesAtZeroNotStaleSpot() {
        // Played from a 40min resume, seeked back to 0, error:
        // recovery must restart at 0, never jump to 40min.
        assertEquals(
            0L,
            PlaybackRecovery.recoveryResumeMs(
                currentPositionMs = 0L,
                pendingSeekTargetMs = -1L,
                hasPlayed = true,
                requestResumeMs = 2_400_000L,
            ),
        )
        // Pending coalesced seek to zero not yet flushed: the
        // intended position wins over the pre-seek position.
        assertEquals(
            0L,
            PlaybackRecovery.recoveryResumeMs(
                currentPositionMs = 2_400_000L,
                pendingSeekTargetMs = 0L,
                hasPlayed = true,
                requestResumeMs = 2_400_000L,
            ),
        )
    }

    @Test
    fun recoveryResumeKeepsRealPositionAndFirstLoadFallback() {
        // Mid-playback error: resume where playback actually is.
        assertEquals(
            900_000L,
            PlaybackRecovery.recoveryResumeMs(
                900_000L, -1L, true, 2_400_000L,
            ),
        )
        // First load failed before the resume seek landed:
        // the request resume point is still the promise.
        assertEquals(
            2_400_000L,
            PlaybackRecovery.recoveryResumeMs(
                0L, -1L, false, 2_400_000L,
            ),
        )
        // Pending seek forward wins too.
        assertEquals(
            1_800_000L,
            PlaybackRecovery.recoveryResumeMs(
                900_000L, 1_800_000L, true, 2_400_000L,
            ),
        )
    }

    // ---- Updater: Content-Range validation ----

    @Test
    fun rangeAppendRequiresExactContentRange() {
        assertTrue(
            Updater.rangeAppendValid(
                "bytes 400-999/1000", 400L, 1000L,
            ),
        )
        assertTrue(
            Updater.rangeAppendValid("bytes 0-999/*", 0L, 1000L),
        )
        // Missing header proves nothing.
        assertFalse(Updater.rangeAppendValid(null, 400L, 1000L))
        assertFalse(Updater.rangeAppendValid("", 400L, 1000L))
        // Starts elsewhere: splicing would corrupt the APK.
        assertFalse(
            Updater.rangeAppendValid(
                "bytes 0-599/1000", 400L, 1000L,
            ),
        )
        assertFalse(
            Updater.rangeAppendValid(
                "bytes 401-999/1000", 400L, 1000L,
            ),
        )
        // Wrong total: a different asset entirely.
        assertFalse(
            Updater.rangeAppendValid(
                "bytes 400-999/2000", 400L, 1000L,
            ),
        )
        // Malformed / inverted / beyond-end ranges refused.
        assertFalse(
            Updater.rangeAppendValid("bytes 400-/1000", 400L, 1000L),
        )
        assertFalse(
            Updater.rangeAppendValid(
                "bytes 999-400/1000", 999L, 1000L,
            ),
        )
        assertFalse(
            Updater.rangeAppendValid(
                "bytes 400-1000/1000", 400L, 1000L,
            ),
        )
    }

    @Test
    fun singleStreamResumeRejectsMismatchedRangeAndRestarts() =
        runBlocking {
            val full = ByteArray(1000) { (it % 251).toByte() }
            val dir = Files.createTempDirectory("phase6").toFile()
            try {
                val tmp = File(dir, "Streamora.apk.part")
                tmp.writeBytes(full.copyOfRange(0, 400))
                MockWebServer().use { server ->
                    server.start()
                    val release = ReleaseInfo(
                        versionName = "9.9.9", tag = "v9.9.9",
                        title = "Streamora v9.9.9", notes = "",
                        apkUrl = server.url("/Streamora.apk")
                            .toString(),
                        apkSize = 1000L,
                        apkDigest = "sha256:" + "a".repeat(64),
                        publishedAt = "",
                    )
                    // Lying 206: claims the tail but sends bytes
                    // from 0 with a Content-Range starting at 0.
                    // Appending would splice head+head.
                    server.enqueue(
                        MockResponse().setResponseCode(206)
                            .setHeader(
                                "Content-Range",
                                "bytes 0-599/1000",
                            )
                            .setBody(
                                okio.Buffer().write(
                                    full.copyOfRange(0, 600),
                                ),
                            ),
                    )
                    // Restart from zero: plain 200 full body.
                    server.enqueue(
                        MockResponse().setResponseCode(200)
                            .setBody(okio.Buffer().write(full)),
                    )
                    assertTrue(
                        Updater.downloadSingleForTest(release, tmp),
                    )
                    assertTrue(tmp.readBytes().contentEquals(full))
                    // First request asked to resume at 400.
                    assertEquals(
                        "bytes=400-",
                        server.takeRequest().getHeader("Range"),
                    )
                    // Restart asked for the whole file.
                    assertNull(server.takeRequest().getHeader("Range"))
                }
            } finally {
                dir.deleteRecursively()
            }
        }

    @Test
    fun singleStreamResumeAppendsOnlyProvenContinuation() =
        runBlocking {
            val full = ByteArray(1000) { (it % 251).toByte() }
            val dir = Files.createTempDirectory("phase6").toFile()
            try {
                val tmp = File(dir, "Streamora.apk.part")
                tmp.writeBytes(full.copyOfRange(0, 400))
                MockWebServer().use { server ->
                    server.start()
                    val release = ReleaseInfo(
                        versionName = "9.9.9", tag = "v9.9.9",
                        title = "Streamora v9.9.9", notes = "",
                        apkUrl = server.url("/Streamora.apk")
                            .toString(),
                        apkSize = 1000L,
                        apkDigest = "sha256:" + "a".repeat(64),
                        publishedAt = "",
                    )
                    // Honest 206 continuation: append, no restart.
                    server.enqueue(
                        MockResponse().setResponseCode(206)
                            .setHeader(
                                "Content-Range",
                                "bytes 400-999/1000",
                            )
                            .setBody(
                                okio.Buffer().write(
                                    full.copyOfRange(400, 1000),
                                ),
                            ),
                    )
                    assertTrue(
                        Updater.downloadSingleForTest(release, tmp),
                    )
                    assertTrue(tmp.readBytes().contentEquals(full))
                    assertEquals(1, server.requestCount)
                }
            } finally {
                dir.deleteRecursively()
            }
        }

    // ---- Updater: transient check keeps known update ----

    @Test
    fun transientCheckNeverClearsKnownUpdate() {
        // Offline / DNS / rate-limit / parse failure: keep.
        assertFalse(UpdaterFlow.clearsKnownUpdate(true, 0))
        assertFalse(UpdaterFlow.clearsKnownUpdate(true, 3))
        // Empty answer proves nothing: keep.
        assertFalse(UpdaterFlow.clearsKnownUpdate(false, 0))
        // Successful check that saw releases, none newer:
        // genuinely latest (or withdrawn): clear.
        assertTrue(UpdaterFlow.clearsKnownUpdate(false, 1))
        assertTrue(UpdaterFlow.clearsKnownUpdate(false, 5))
    }

    // ---- Updater: manifest validation ----

    private fun manifest(
        digest: String = "sha256:" + "b".repeat(64),
        size: String = "12345",
    ) = """{"releases":[{"version":"1.2.401","tag":"v1.2.401",
        "apkUrl":"https://github.com/x/Streamora.apk",
        "apkSize":$size,"apkDigest":"$digest"}]}"""

    @Test
    fun manifestRejectsNonHexDigestAndMissingSize() {
        assertEquals(1, Updater.parseManifest(manifest()).size)
        // Non-hex, short, overlong, missing prefix, empty.
        assertTrue(
            Updater.parseManifest(
                manifest(digest = "sha256:" + "z".repeat(64)),
            ).isEmpty(),
        )
        assertTrue(
            Updater.parseManifest(
                manifest(digest = "sha256:abc"),
            ).isEmpty(),
        )
        assertTrue(
            Updater.parseManifest(
                manifest(digest = "sha256:" + "b".repeat(65)),
            ).isEmpty(),
        )
        assertTrue(
            Updater.parseManifest(
                manifest(digest = "b".repeat(64)),
            ).isEmpty(),
        )
        assertTrue(
            Updater.parseManifest(manifest(digest = "")).isEmpty(),
        )
        // Missing / zero / negative / non-numeric size.
        assertTrue(
            Updater.parseManifest(manifest(size = "0")).isEmpty(),
        )
        assertTrue(
            Updater.parseManifest(manifest(size = "-5")).isEmpty(),
        )
        assertTrue(
            Updater.parseManifest(
                """{"releases":[{"version":"1.2.401",
                "tag":"v1.2.401",
                "apkUrl":"https://github.com/x/Streamora.apk",
                "apkDigest":"sha256:${"b".repeat(64)}"}]}""",
            ).isEmpty(),
        )
        // Uppercase hex is still a real digest, normalized.
        val upper = Updater.parseManifest(
            manifest(digest = "sha256:" + "B".repeat(64)),
        )
        assertEquals(1, upper.size)
        assertEquals(
            "sha256:" + "b".repeat(64), upper[0].apkDigest,
        )
        assertEquals(12345L, upper[0].apkSize)
    }

    // ---- Ratings: canonical-ID cache key ----

    private fun film(
        id: String,
        canonicalId: String,
        type: ContentType = ContentType.VOD,
    ) = StreamItem(
        id = id,
        name = "Dune 2021",
        type = type,
        releaseDate = "2021",
        canonicalId = canonicalId,
    )

    @Test
    fun sameTitleSameYearDifferentFilmsNeverShareRating() {
        val a = film("1", "imdb:tt1160419")
        val b = film("2", "imdb:tt9999999")
        assertTrue(
            ImdbRatings.cacheKey(a) != ImdbRatings.cacheKey(b),
        )
        // Same film, another provider copy: same key.
        assertEquals(
            ImdbRatings.cacheKey(a),
            ImdbRatings.cacheKey(film("3", "imdb:tt1160419")),
        )
        // TMDB namespace keys separately from IMDb namespace.
        assertTrue(
            ImdbRatings.cacheKey(a) !=
                ImdbRatings.cacheKey(film("4", "tmdb:movie:438631")),
        )
        // A rating recorded for A is invisible to B.
        val keyA = ImdbRatings.cacheKey(a)
        try {
            ImdbRatings.resolved[keyA] = "8.0|tt1160419|Sci-Fi|20000"
            assertEquals(8.0, ImdbRatings.ratingFor(a)!!, 0.001)
            assertNull(ImdbRatings.ratingFor(b))
        } finally {
            ImdbRatings.resolved.remove(keyA)
        }
    }

    @Test
    fun ratingKeyFallsBackToTitleYearWithoutCanonicalId() {
        val plain = film("1", "")
        val plainCopy = film("2", "")
        assertEquals(
            ImdbRatings.cacheKey(plain),
            ImdbRatings.cacheKey(plainCopy),
        )
        assertFalse(ImdbRatings.cacheKey(plain).startsWith("VOD|cid|"))
        // Kind-mismatched canonical id names a different
        // title: never keys (audit #1).
        val mismatched = film(
            "3", "tmdb:movie:438631", ContentType.SERIES,
        )
        assertFalse(
            ImdbRatings.cacheKey(mismatched)
                .startsWith("SERIES|cid|"),
        )
        // Garbage canonical id never keys either.
        assertFalse(
            ImdbRatings.cacheKey(film("4", "imdb:tt12"))
                .startsWith("VOD|cid|"),
        )
    }

    // ---- Ratings: TMDB backup expiry like IMDb ----

    @Test
    fun tmdbBackupExpiresAfterThirtyDaysLikeImdb() {
        val today = 20_000L
        // Fresh hit: done. 29 days: done. 30 days: refresh.
        assertFalse(TmdbRatings.retryDue("6.8|Comedy|$today", today))
        assertFalse(
            TmdbRatings.retryDue("6.8|Comedy|${today - 29}", today),
        )
        assertTrue(
            TmdbRatings.retryDue("6.8|Comedy|${today - 30}", today),
        )
        assertTrue(
            TmdbRatings.retryDue("6.8|Comedy|${today - 365}", today),
        )
        // Unstamped / rating-only hits backfill once.
        assertTrue(TmdbRatings.retryDue("6.8|Comedy", today))
        assertTrue(TmdbRatings.retryDue("6.8", today))
        // Miss/ambiguous cadence unchanged.
        assertFalse(TmdbRatings.retryDue("!${today - 6}", today))
        assertTrue(TmdbRatings.retryDue("!${today - 7}", today))
        assertFalse(TmdbRatings.retryDue("?$today", today))
        assertTrue(TmdbRatings.retryDue("?${today - 1}", today))
        assertTrue(TmdbRatings.retryDue(null, today))
    }

    @Test
    fun tmdbRefreshNeverErasesKnownBackupRating() {
        val item = film("1", "imdb:tt1160419")
        val key = TmdbRatings.cacheKey(item)
        val today = System.currentTimeMillis() / 86_400_000L
        try {
            // Stale hit due for refresh; refresh answers miss,
            // ambiguous, then matched-but-unrated: the known
            // backup rating survives every one (restamped).
            TmdbRatings.resolved[key] =
                "6.8|Comedy|${today - 31}"
            assertTrue(TmdbRatings.needsResolve(item))
            TmdbRatings.recordMiss(item)
            assertEquals(6.8, TmdbRatings.ratingFor(item)!!, 0.001)
            TmdbRatings.recordAmbiguous(item)
            assertEquals(6.8, TmdbRatings.ratingFor(item)!!, 0.001)
            TmdbRatings.recordDefinitive(item, 0.0, listOf("Comedy"))
            assertEquals(6.8, TmdbRatings.ratingFor(item)!!, 0.001)
            // A fresh plausible answer replaces it.
            TmdbRatings.resolved[key] =
                "6.8|Comedy|${today - 31}"
            TmdbRatings.recordDefinitive(item, 7.1, listOf("Drama"))
            assertEquals(7.1, TmdbRatings.ratingFor(item)!!, 0.001)
            assertFalse(TmdbRatings.needsResolve(item))
        } finally {
            TmdbRatings.resolved.remove(key)
        }
    }
}

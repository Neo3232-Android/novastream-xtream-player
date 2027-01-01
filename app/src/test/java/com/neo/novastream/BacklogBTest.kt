package com.neo.novastream

import com.neo.novastream.data.ContentType
import com.neo.novastream.data.DownloadEntry
import com.neo.novastream.data.DownloadGroups
import com.neo.novastream.data.DownloadOutcome
import com.neo.novastream.data.MediaDownloads
import com.neo.novastream.data.Profile
import com.neo.novastream.data.ProfileType
import com.neo.novastream.data.SegmentedDownloader
import com.neo.novastream.data.StreamFormat
import com.neo.novastream.data.WatchTogether
import com.neo.novastream.data.XtreamApi
import com.neo.novastream.player.CastSupport
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Backlog track B: backup-server playback failover, Watch Together
 * guest auto-switch decisions, cast progress, download
 * retry/resume/HTML rejection/max-1 serialization.
 */
class BacklogBTest {

    private fun profile(
        server: String = "http://primary.example:8080",
        backup: String = "http://backup.example:8080",
        type: ProfileType = ProfileType.XTREAM,
    ) = Profile(
        id = "p1", name = "Test", type = type,
        server = server, username = "user", backupServer = backup,
    )

    // ---- Backup-server failover playback URLs ----

    @Test
    fun `backup profile swaps host and keeps credentials`() {
        val backup = XtreamApi.backupProfile(profile())!!
        assertEquals("http://backup.example:8080", backup.server)
        assertEquals("http://primary.example:8080", backup.backupServer)
        assertEquals(
            "http://primary.example:8080/movie/user/pass/42.mp4",
            XtreamApi.movieUrl(profile(), "pass", "42", "mp4"),
        )
        assertEquals(
            "http://backup.example:8080/movie/user/pass/42.mp4",
            XtreamApi.movieUrl(backup, "pass", "42", "mp4"),
        )
        assertEquals(
            "http://backup.example:8080/live/user/pass/7.m3u8",
            XtreamApi.liveUrl(backup, "pass", "7", StreamFormat.HLS),
        )
        assertEquals(
            "http://backup.example:8080/series/user/pass/9.mkv",
            XtreamApi.episodeUrl(backup, "pass", "9", "mkv"),
        )
    }

    @Test
    fun `no distinct backup means no failover`() {
        assertNull(XtreamApi.backupProfile(profile(backup = "")))
        assertNull(
            XtreamApi.backupProfile(
                profile(backup = "http://primary.example:8080/")
            )
        )
        assertNull(
            XtreamApi.backupProfile(profile(type = ProfileType.M3U))
        )
        assertNull(XtreamApi.fallbackProfile(profile(backup = ""), false))
    }

    @Test
    fun `catalog from backup plays backup first, primary fallback`() {
        val p = profile()
        assertEquals(
            "http://primary.example:8080",
            XtreamApi.effectiveProfile(p, catalogViaBackup = false).server,
        )
        assertEquals(
            "http://backup.example:8080",
            XtreamApi.fallbackProfile(p, catalogViaBackup = false)!!.server,
        )
        assertEquals(
            "http://backup.example:8080",
            XtreamApi.effectiveProfile(p, catalogViaBackup = true).server,
        )
        assertEquals(
            "http://primary.example:8080",
            XtreamApi.fallbackProfile(p, catalogViaBackup = true)!!.server,
        )
    }

    // ---- Watch Together guest auto-switch ----

    private fun identity(
        title: String = "The Movie",
        season: Int? = null,
        episode: Int? = null,
        type: String = "VOD",
        aliases: List<String> = emptyList(),
    ) = WatchTogether.Identity(
        title = title, canonicalTitle = title, type = type,
        season = season, episode = episode, aliases = aliases,
    )

    @Test
    fun `same title detection covers episode and alias changes`() {
        assertTrue(WatchTogether.sameTitle(identity(), identity()))
        assertFalse(
            WatchTogether.sameTitle(
                identity(season = 1, episode = 2, type = "SERIES"),
                identity(season = 1, episode = 3, type = "SERIES"),
            )
        )
        assertFalse(
            WatchTogether.sameTitle(
                identity(title = "Movie A"), identity(title = "Movie B")
            )
        )
        assertFalse(
            WatchTogether.sameTitle(
                identity(type = "VOD"), identity(type = "SERIES")
            )
        )
        assertTrue(
            WatchTogether.sameTitle(
                identity(title = "Film", aliases = listOf("The Movie")),
                identity(),
            )
        )
    }

    @Test
    fun `guest switch decision dedupes attempts`() {
        val guest = identity(season = 1, episode = 2, type = "SERIES")
        val host = identity(season = 1, episode = 3, type = "SERIES")
        assertEquals(
            WatchTogether.GuestSwitch.NONE,
            WatchTogether.guestSwitchDecision(guest, guest, emptySet()),
        )
        assertEquals(
            WatchTogether.GuestSwitch.NONE,
            WatchTogether.guestSwitchDecision(guest, null, emptySet()),
        )
        assertEquals(
            WatchTogether.GuestSwitch.SWITCH,
            WatchTogether.guestSwitchDecision(guest, host, emptySet()),
        )
        assertEquals(
            WatchTogether.GuestSwitch.ALREADY_TRIED,
            WatchTogether.guestSwitchDecision(
                guest, host,
                setOf(WatchTogether.identityKey(host)),
            ),
        )
        val hostNext = identity(season = 1, episode = 4, type = "SERIES")
        assertEquals(
            WatchTogether.GuestSwitch.SWITCH,
            WatchTogether.guestSwitchDecision(
                guest, hostNext,
                setOf(WatchTogether.identityKey(host)),
            ),
        )
    }

    @Test
    fun `projected host position removes transit lag, capped`() {
        assertEquals(
            10_400L,
            WatchTogether.projectedHostPosition(
                hostPositionMs = 10_000L, hostPlaying = true,
                executeAtLocalMs = 1_000L, nowLocalMs = 1_400L,
            ),
        )
        assertEquals(
            10_000L,
            WatchTogether.projectedHostPosition(
                10_000L, false, 1_000L, 9_000L,
            ),
        )
        assertEquals(
            15_000L,
            WatchTogether.projectedHostPosition(
                10_000L, true, 0L, 600_000L,
            ),
        )
        // positionMs is the position AT executeAt (v1.2.399):
        // 4s before a scheduled resume the host is still
        // 4s behind that point, not already there.
        assertEquals(
            6_000L,
            WatchTogether.projectedHostPosition(
                10_000L, true, 5_000L, 1_000L,
            ),
        )
    }

    @Test
    fun `drift over half a second hard seeks, under does not`() {
        assertEquals(
            WatchTogether.SyncAction.NONE,
            WatchTogether.syncDecision(10_000, true, 10_500, true),
        )
        assertEquals(
            WatchTogether.SyncAction.HARD_SEEK,
            WatchTogether.syncDecision(10_000, true, 10_501, true),
        )
    }

    // ---- Cast progress not overwritten ----

    @Test
    fun `cast position wins over stale local position`() {
        assertEquals(
            600_000L,
            CastSupport.persistPositionMs(
                castActive = true,
                localPositionMs = 60_000L,
                castPositionMs = 600_000L,
            ),
        )
        assertEquals(
            30_000L,
            CastSupport.persistPositionMs(true, 60_000L, 30_000L),
        )
        assertEquals(
            60_000L,
            CastSupport.persistPositionMs(false, 60_000L, 600_000L),
        )
        assertEquals(
            60_000L,
            CastSupport.persistPositionMs(true, 60_000L, 0L),
        )
        assertEquals(
            3_600_000L,
            CastSupport.persistDurationMs(true, 0L, 3_600_000L),
        )
        assertEquals(
            3_600_000L,
            CastSupport.persistDurationMs(false, 3_600_000L, 0L),
        )
    }

    // ---- Downloads ----

    @Test
    fun `segments capped by account max connections, default one`() {
        val big = 700L * 1024 * 1024
        assertEquals(1, SegmentedDownloader.effectiveSegments(big, 1))
        assertEquals(1, SegmentedDownloader.effectiveSegments(big, 0))
        assertEquals(2, SegmentedDownloader.effectiveSegments(big, 2))
        assertEquals(4, SegmentedDownloader.effectiveSegments(big, 8))
        assertEquals(
            1,
            SegmentedDownloader.effectiveSegments(5L * 1024 * 1024, 8),
        )
    }

    @Test
    fun `downloads are serialized through a single gate`() {
        assertTrue(MediaDownloads.gate.tryAcquire())
        try {
            assertFalse(MediaDownloads.gate.tryAcquire())
        } finally {
            MediaDownloads.gate.release()
        }
    }

    @Test
    fun `html pages are detected by type and sniffing`() {
        assertTrue(
            SegmentedDownloader.isHtmlContentType("text/html; charset=UTF-8")
        )
        assertTrue(
            SegmentedDownloader.isHtmlContentType("application/xhtml+xml")
        )
        assertFalse(SegmentedDownloader.isHtmlContentType("video/mp4"))
        assertFalse(SegmentedDownloader.isHtmlContentType(null))
        assertTrue(
            SegmentedDownloader.looksLikeHtml(
                "<!DOCTYPE html><html>blocked</html>".toByteArray()
            )
        )
        assertTrue(
            SegmentedDownloader.looksLikeHtml(
                "  \n<html><body>login</body>".toByteArray()
            )
        )
        val mp4 = byteArrayOf(0, 0, 0, 24) +
            "ftypisom".toByteArray() + ByteArray(16)
        assertFalse(SegmentedDownloader.looksLikeHtml(mp4))
        assertFalse(SegmentedDownloader.looksLikeHtml(ByteArray(0)))
    }

    @Test
    fun `part meta round trips and rejects garbage`() {
        val meta = SegmentedDownloader.PartMeta(
            total = 123_456L, segments = 4,
            completedSegments = setOf(0, 2),
            identity = SegmentedDownloader.partIdentity(
                "https://example.com/movie.mp4"
            ),
        )
        assertEquals(
            meta,
            SegmentedDownloader.decodePartMeta(
                SegmentedDownloader.encodePartMeta(meta)
            ),
        )
        assertNull(SegmentedDownloader.decodePartMeta(null))
        assertNull(SegmentedDownloader.decodePartMeta("garbage"))
        assertNull(SegmentedDownloader.decodePartMeta("v2 10 1 "))
        assertEquals("", SegmentedDownloader.decodePartMeta("v1 100 2 0,7")!!.identity)
    }

    private fun rangeDispatcher(
        body: ByteArray,
        contentType: String = "video/mp4",
    ): Dispatcher = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val range = request.getHeader("Range")
            if (range == null) {
                return MockResponse().setResponseCode(200)
                    .setHeader("Content-Type", contentType)
                    .setBody(Buffer().write(body))
            }
            val match = Regex("""bytes=(\d+)-(\d*)""").find(range)!!
            val start = match.groupValues[1].toInt()
            val end = match.groupValues[2].toIntOrNull()
                ?: (body.size - 1)
            if (start >= body.size) {
                return MockResponse().setResponseCode(416)
            }
            val slice = body.copyOfRange(
                start, minOf(end + 1, body.size),
            )
            return MockResponse().setResponseCode(206)
                .setHeader("Content-Type", contentType)
                .setHeader(
                    "Content-Range",
                    "bytes $start-${start + slice.size - 1}/${body.size}",
                )
                .setBody(Buffer().write(slice))
        }
    }

    @Test
    fun `html response is rejected and never saved as mp4`() = runBlocking {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) =
                    MockResponse().setResponseCode(200)
                        .setHeader("Content-Type", "text/html")
                        .setBody("<html><body>login</body></html>")
            }
            server.start()
            val dir = Files.createTempDirectory("dl-html").toFile()
            val dest = File(dir, "movie.mp4")
            val outcome = SegmentedDownloader.download(
                url = server.url("/movie/user/pass/1.mp4").toString(),
                dest = dest,
                userAgent = "test",
            ) { _, _ -> }
            assertEquals(DownloadOutcome.HTML_REJECTED, outcome)
            assertFalse(dest.exists())
            assertFalse(File(dir, "movie.mp4.part").exists())
        }
    }

    @Test
    fun `html body disguised as mp4 is rejected by sniffing`() = runBlocking {
        val html = "<!doctype html><html><body>blocked</body></html>"
            .toByteArray()
        MockWebServer().use { server ->
            server.dispatcher = rangeDispatcher(html, "video/mp4")
            server.start()
            val dir = Files.createTempDirectory("dl-sniff").toFile()
            val dest = File(dir, "movie.mp4")
            val outcome = SegmentedDownloader.download(
                url = server.url("/movie.mp4").toString(),
                dest = dest,
                userAgent = "test",
            ) { _, _ -> }
            assertEquals(DownloadOutcome.HTML_REJECTED, outcome)
            assertFalse(dest.exists())
            assertFalse(File(dir, "movie.mp4.part").exists())
        }
    }

    @Test
    fun `failed download resumes from part file`() = runBlocking {
        val body = ByteArray(100_000) { (it % 251).toByte() }
        MockWebServer().use { server ->
            server.dispatcher = rangeDispatcher(body)
            server.start()
            val dir = Files.createTempDirectory("dl-resume").toFile()
            val dest = File(dir, "episode.mp4")
            val part = File(dir, "episode.mp4.part")
            part.writeBytes(body.copyOfRange(0, 40_000))
            File(dir, "episode.mp4.part.meta").writeText(
                SegmentedDownloader.encodePartMeta(
                    SegmentedDownloader.PartMeta(
                        total = body.size.toLong(), segments = 1,
                        identity = SegmentedDownloader.partIdentity(
                            server.url("/episode.mp4").toString()
                        ),
                    )
                )
            )
            val outcome = SegmentedDownloader.download(
                url = server.url("/episode.mp4").toString(),
                dest = dest,
                userAgent = "test",
                maxConnections = 1,
            ) { _, _ -> }
            assertEquals(DownloadOutcome.SUCCESS, outcome)
            assertTrue(dest.readBytes().contentEquals(body))
            assertFalse(part.exists())
            val ranges = generateSequence { server.takeRequest() }
                .take(server.requestCount)
                .mapNotNull { it.getHeader("Range") }
                .toList()
            assertTrue(ranges.contains("bytes=40000-"))
        }
    }

    @Test
    fun `complete part finalizes without redownloading`() = runBlocking {
        val body = ByteArray(50_000) { (it % 241).toByte() }
        MockWebServer().use { server ->
            server.dispatcher = rangeDispatcher(body)
            server.start()
            val dir = Files.createTempDirectory("dl-complete").toFile()
            val dest = File(dir, "movie.mp4")
            File(dir, "movie.mp4.part").writeBytes(body)
            File(dir, "movie.mp4.part.meta").writeText(
                SegmentedDownloader.encodePartMeta(
                    SegmentedDownloader.PartMeta(
                        total = body.size.toLong(), segments = 1,
                        identity = SegmentedDownloader.partIdentity(
                            server.url("/movie.mp4").toString()
                        ),
                    )
                )
            )
            val outcome = SegmentedDownloader.download(
                url = server.url("/movie.mp4").toString(),
                dest = dest,
                userAgent = "test",
            ) { _, _ -> }
            assertEquals(DownloadOutcome.SUCCESS, outcome)
            assertTrue(dest.readBytes().contentEquals(body))
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun `gone primary falls back to backup url`() = runBlocking {
        val body = ByteArray(60_000) { (it % 239).toByte() }
        MockWebServer().use { primary ->
            primary.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) =
                    MockResponse().setResponseCode(404)
            }
            primary.start()
            MockWebServer().use { backup ->
                backup.dispatcher = rangeDispatcher(body)
                backup.start()
                val dir = Files.createTempDirectory("dl-fallback").toFile()
                val dest = File(dir, "movie.mp4")
                val outcome = SegmentedDownloader.download(
                    url = primary.url("/movie.mp4").toString(),
                    dest = dest,
                    userAgent = "test",
                    fallbackUrl = backup.url("/movie.mp4").toString(),
                ) { _, _ -> }
                assertEquals(DownloadOutcome.SUCCESS, outcome)
                assertTrue(dest.readBytes().contentEquals(body))
            }
        }
    }

    // ---- Downloads episode identity ----

    @Test
    fun `download season episode from stored fields or title`() {
        val stored = DownloadEntry(
            downloadId = -1, title = "Show — S9 E9 Renamed",
            fileName = "x.mp4", type = ContentType.SERIES,
            episodeId = "e2", season = 1, episodeNum = 2,
        )
        assertEquals(1 to 2, DownloadGroups.seasonEpisode(stored))
        val legacy = DownloadEntry(
            downloadId = -2, title = "Show — S2 E5 Old Entry",
            fileName = "y.mp4", type = ContentType.SERIES,
        )
        assertEquals(2 to 5, DownloadGroups.seasonEpisode(legacy))
    }
}

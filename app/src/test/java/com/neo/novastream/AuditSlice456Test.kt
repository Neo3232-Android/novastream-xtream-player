package com.neo.novastream

import com.neo.novastream.data.Catalog
import com.neo.novastream.data.ConnectionBudget
import com.neo.novastream.data.ContinuePersistPolicy
import com.neo.novastream.data.DownloadEntry
import com.neo.novastream.data.RecordingJob
import com.neo.novastream.data.RecordingJobState
import com.neo.novastream.data.RecordingOccurrence
import com.neo.novastream.data.RecordingPlanner
import com.neo.novastream.data.StreamItem
import com.neo.novastream.player.CastCredentialGuard
import com.neo.novastream.player.DlnaRelay
import com.neo.novastream.ui.DownloadsViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Audit slices 4-6 (v1.2.228 tree): one connection budget,
 * resume-zero / recording / stopped-download safety, and cast
 * relay opacity + fail-closed credential detection.
 */
class AuditSlice456Test {

    @After fun tearDown() {
        ConnectionBudget.resetForTest()
        DlnaRelay.segmentRegistry.clear()
    }

    // ---- Slice 4: one connection budget ----

    @Test fun unknownLimitIsOneNeverUnlimited() {
        assertEquals(1, ConnectionBudget.effectiveLimit(null))
        assertEquals(1, ConnectionBudget.effectiveLimit(0))
        assertEquals(1, ConnectionBudget.effectiveLimit(-3))
        assertEquals(2, ConnectionBudget.effectiveLimit(2))
        assertFalse(ConnectionBudget.showMultiView(null))
        assertFalse(ConnectionBudget.showMultiView(0))
        assertFalse(ConnectionBudget.showMultiView(1))
        assertTrue(ConnectionBudget.showMultiView(2))
    }

    @Test fun playbackAndCastCountOnceDownloadsYield() {
        val active = ConnectionBudget.Active(
            playback = 1, cast = 1,
        )
        // Same stream, one owner: total is 1, not 2.
        assertEquals(1, active.total)
        // Max-1: a download must wait for playback/cast.
        assertNotNull(
            ConnectionBudget.downloadBlockReason(1, active, 1),
        )
        // Limit 2 with one stream: one segment may run...
        assertNull(
            ConnectionBudget.downloadBlockReason(2, active, 1),
        )
        // ...but two segments would exceed the budget.
        assertNotNull(
            ConnectionBudget.downloadBlockReason(2, active, 2),
        )
        // Nothing else running: download never blocked.
        assertNull(
            ConnectionBudget.downloadBlockReason(
                1, ConnectionBudget.Active(), 1,
            ),
        )
        assertFalse(
            ConnectionBudget.canStart(
                1, active, ConnectionBudget.Use.RECORDING,
            ),
        )
        assertEquals(
            0,
            ConnectionBudget.remaining(
                1, active, ConnectionBudget.Use.DOWNLOAD,
            ),
        )
    }

    @Test fun recordingWaitsForPlaybackButNotDownloads() {
        // Own intent lease + a running download: downloads
        // yield to recording, so no block.
        assertNull(
            ConnectionBudget.recordingBlockReason(
                1,
                ConnectionBudget.Active(
                    downloads = 1, recordings = 1,
                ),
            ),
        )
        // Playback holds the only slot: recording waits.
        assertNotNull(
            ConnectionBudget.recordingBlockReason(
                1,
                ConnectionBudget.Active(
                    playback = 1, recordings = 1,
                ),
            ),
        )
        // Another recording on max-1 also blocks.
        assertNotNull(
            ConnectionBudget.recordingBlockReason(
                1,
                ConnectionBudget.Active(recordings = 2),
            ),
        )
    }

    @Test fun registryLeasesCountAndReleaseOnce() {
        ConnectionBudget.setProviderLimit(1)
        val playback = ConnectionBudget.acquire(
            ConnectionBudget.Use.PLAYBACK,
        )
        assertNotNull(
            ConnectionBudget.downloadBlockReasonNow(1),
        )
        playback.close()
        playback.close() // idempotent
        assertNull(ConnectionBudget.downloadBlockReasonNow(1))
        assertEquals(0, ConnectionBudget.snapshot().total)
        ConnectionBudget.setCount(
            ConnectionBudget.Use.MULTIVIEW, 2,
        )
        assertEquals(2, ConnectionBudget.snapshot().multiview)
        ConnectionBudget.setCount(
            ConnectionBudget.Use.MULTIVIEW, 0,
        )
        assertEquals(0, ConnectionBudget.snapshot().total)
    }

    @Test fun epgEntryHiddenOnlyWhenCatalogHasNoEpg() {
        // Still loading: unknown, keep the entry.
        assertTrue(ConnectionBudget.hasEpgData(null))
        // Provider with no EPG signal at all.
        assertFalse(
            ConnectionBudget.hasEpgData(
                Catalog(
                    live = listOf(
                        StreamItem(id = "1", name = "Chan"),
                    ),
                ),
            ),
        )
        assertTrue(
            ConnectionBudget.hasEpgData(
                Catalog(
                    live = listOf(
                        StreamItem(
                            id = "1", name = "Chan",
                            epgChannelId = "chan.epg",
                        ),
                    ),
                ),
            ),
        )
        assertTrue(
            ConnectionBudget.hasEpgData(
                Catalog(epgUrl = "http://x/epg.xml"),
            ),
        )
        assertTrue(
            ConnectionBudget.hasEpgData(
                Catalog(
                    live = listOf(
                        StreamItem(
                            id = "1", name = "Chan",
                            tvArchive = true,
                        ),
                    ),
                ),
            ),
        )
    }

    // ---- Slice 5: resume-zero, recording, stopped downloads ----

    @Test fun resumeZeroNeverDeletesSavedSpot() {
        val saved = listOf(3_600_000L, 0L, 0L)
        // Ticker/stop/error at zero or near-zero: preserve.
        assertTrue(
            ContinuePersistPolicy.shouldPreserveResume(
                0L, finished = false, saved,
            ),
        )
        assertTrue(
            ContinuePersistPolicy.shouldPreserveResume(
                2_000L, finished = false, saved,
            ),
        )
        // A real position replaces the saved spot.
        assertFalse(
            ContinuePersistPolicy.shouldPreserveResume(
                60_000L, finished = false, saved,
            ),
        )
        // Finished (>95%) still clears Continue.
        assertFalse(
            ContinuePersistPolicy.shouldPreserveResume(
                0L, finished = true, saved,
            ),
        )
        // Nothing saved: nothing to preserve.
        assertFalse(
            ContinuePersistPolicy.shouldPreserveResume(
                0L, finished = false, listOf(0L, 0L),
            ),
        )
    }

    private fun occurrence(
        ruleId: String = "rec:p:1:1000",
        channelId: String = "1",
        title: String = "News",
        start: Long = 1_000L,
    ) = RecordingOccurrence(
        ruleId = ruleId,
        channelId = channelId,
        title = title,
        programStartEpochSec = start,
        programEndEpochSec = start + 3600,
        captureStartEpochSec = start,
        captureEndEpochSec = start + 3600,
    )

    @Test fun recordingFileNamesAreUniquePerOccurrence() {
        val a = RecordingPlanner.fileNameFor(occurrence())
        // Same title + start, different channel/rule: no clash.
        val b = RecordingPlanner.fileNameFor(
            occurrence(ruleId = "rec:p:2:1000", channelId = "2"),
        )
        assertNotEquals(a, b)
        // Same occurrence (kill-resume) finds its own file.
        assertEquals(a, RecordingPlanner.fileNameFor(occurrence()))
        assertTrue(a.endsWith(".ts"))
    }

    @Test fun recordingKillResumeRequeuesOnlyRecording() {
        val recording = RecordingJob(
            id = "j1", occurrence = occurrence(),
            state = RecordingJobState.RECORDING,
        )
        assertEquals(
            RecordingJobState.SCHEDULED,
            recording.requeueAfterKill(5_000L).state,
        )
        val done = recording.copy(
            state = RecordingJobState.COMPLETED,
        )
        assertEquals(
            RecordingJobState.COMPLETED,
            done.requeueAfterKill(5_000L).state,
        )
    }

    @Test fun recordingDiskCapStopsBeforeFillingDisk() {
        val usable = 500L * 1024 * 1024
        val cap = RecordingPlanner.captureByteCap(usable, 0L)
        assertEquals(
            usable - RecordingPlanner.DISK_RESERVE_BYTES, cap,
        )
        assertFalse(RecordingPlanner.diskCapReached(cap - 1, cap))
        assertTrue(RecordingPlanner.diskCapReached(cap, cap))
        // Existing partial file counts toward the cap.
        assertEquals(
            1_000L + usable -
                RecordingPlanner.DISK_RESERVE_BYTES,
            RecordingPlanner.captureByteCap(usable, 1_000L),
        )
        // Unknown free space: no cap.
        assertEquals(
            Long.MAX_VALUE,
            RecordingPlanner.captureByteCap(-1L, 0L),
        )
        assertFalse(
            RecordingPlanner.diskCapReached(
                Long.MAX_VALUE - 1, Long.MAX_VALUE,
            ),
        )
        // Nearly-full disk: cap is the existing file, so the
        // first write trips it instead of filling the disk.
        assertEquals(
            10L,
            RecordingPlanner.captureByteCap(1_000L, 10L),
        )
    }

    @Test fun stoppedDownloadNeverAutoResumes() {
        fun entry(id: Long, paused: Boolean) = DownloadEntry(
            downloadId = id, title = "T$id",
            fileName = "t$id.mkv", paused = paused,
        )
        val entries = listOf(
            entry(-1L, paused = false), // interrupted: resume
            entry(-2L, paused = true), // user stopped/paused
        )
        val auto = DownloadsViewModel.autoResumeEntries(
            entries, activeIds = emptySet(),
            completedIds = emptySet(),
        )
        assertEquals(listOf(-1L), auto.map { it.downloadId })
        // Stopped entries restore into the paused set.
        assertEquals(
            setOf(-2L),
            DownloadsViewModel.restoredPausedIds(entries),
        )
    }

    // ---- Slice 6: cast relay opacity + fail-closed guard ----

    @Test fun segmentIdsAreOpaqueBoundedAndDeduplicated() {
        var next = 0
        val registry = DlnaRelay.SegmentRegistry(
            capacity = 3,
            idSupplier = { "id${next++}" },
        )
        val url = "http://srv/movie/user/pass/1.ts"
        assertEquals("id0", registry.register(url))
        // Same URL, same ID (live playlist refresh).
        assertEquals("id0", registry.register(url))
        registry.register("http://srv/a.ts")
        registry.register("http://srv/b.ts")
        registry.register("http://srv/c.ts")
        // Bounded: eldest evicted past capacity.
        assertEquals(3, registry.size)
        assertNull(registry.resolve("id0"))
        assertEquals(
            "http://srv/c.ts", registry.resolve("id3"),
        )
        registry.clear()
        assertEquals(0, registry.size)
    }

    @Test fun rewrittenPlaylistLeaksNoUpstreamUrl() {
        val registry = DlnaRelay.SegmentRegistry()
        val playlist = """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="http://srv/live/user/pass/key.bin"
            #EXTINF:6.0,
            http://srv/live/user/pass/seg1.ts
        """.trimIndent()
        val out = DlnaRelay.rewritePlaylist(
            playlist,
            "http://srv/live/user/pass/index.m3u8",
            "http://192.168.1.9:9/s/tok/seg/",
            registry,
        )
        assertFalse(out.contains("srv"))
        assertFalse(out.contains("user"))
        assertFalse(out.contains("pass"))
        // IDs resolve only through the phone registry.
        val id = out.lines()[3].substringAfterLast('/')
        assertEquals(
            "http://srv/live/user/pass/seg1.ts",
            registry.resolve(id),
        )
    }

    @Test fun credentialDetectorFailsClosed() {
        val guard = CastCredentialGuard
        // Xtream shape behind a prefix and %2F-encoded.
        assertTrue(
            guard.isCredentialBearing(
                "http://srv/iptv/movie/user/pass/1.mkv",
            ),
        )
        assertTrue(
            guard.isCredentialBearing(
                "http://srv/movie%2Fuser%2Fpass%2F1.mkv",
            ),
        )
        // Percent-encoded sensitive query key.
        assertTrue(
            guard.isCredentialBearing(
                "http://srv/v.mp4?%75sername=u",
            ),
        )
        // Sensitive path segment with a value.
        assertTrue(
            guard.isCredentialBearing(
                "http://srv/token/abc123/video.mp4",
            ),
        )
        // Fragment parameters.
        assertTrue(
            guard.isCredentialBearing(
                "http://srv/v.mp4#access_token=abc",
            ),
        )
        // Non-http and malformed: fail closed.
        assertTrue(guard.isCredentialBearing("rtsp://srv/v"))
        assertTrue(guard.isCredentialBearing("not a url"))
        assertTrue(guard.isCredentialBearing(""))
        // Relay token URLs stay the safe route.
        assertFalse(
            guard.isCredentialBearing(
                "http://192.168.1.9:9/s/0123456789abcdef01234567/video.mkv",
            ),
        )
        assertFalse(
            guard.isCredentialBearing(
                "http://192.168.1.9:9/s/0123456789abcdef01234567/seg/" +
                    "0123456789abcdef0123456789abcdef",
            ),
        )
        assertFalse(
            guard.isCredentialBearing(
                "https://cdn.example/movies/title.mp4",
            ),
        )
    }

    @Test fun srtSidecarConvertsToWebVtt() {
        val vtt = DlnaRelay.srtToVtt(
            """
            1
            00:00:01,000 --> 00:00:03,500
            مرحبا

            2
            00:00:04,000 --> 00:00:05,000
            بالعالم
            """.trimIndent() + "\n",
        )
        assertTrue(vtt.startsWith("WEBVTT\n\n"))
        assertTrue(vtt.contains("00:00:01.000 --> 00:00:03.500"))
        assertTrue(vtt.contains("مرحبا"))
        assertEquals("", DlnaRelay.srtToVtt("  "))
    }
}

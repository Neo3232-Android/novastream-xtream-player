package com.neo.novastream

import com.neo.novastream.data.MediaDownloads
import com.neo.novastream.data.MediaDownloadProgress
import com.neo.novastream.data.SegmentedDownloader
import kotlinx.coroutines.Job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.2.19: segmented download planning (parallel/resume/reconnect). */
class MediaDownloadTest {

    @Test
    fun `segment count scales with size`() {
        assertEquals(1, SegmentedDownloader.segmentCount(5L * 1024 * 1024))
        assertEquals(2, SegmentedDownloader.segmentCount(32L * 1024 * 1024))
        assertEquals(4, SegmentedDownloader.segmentCount(700L * 1024 * 1024))
        assertEquals(4, SegmentedDownloader.segmentCount(2L * 1024 * 1024 * 1024))
    }

    @Test
    fun `content range total parses`() {
        assertEquals(
            734003200L,
            SegmentedDownloader.parseContentRangeTotal(
                "bytes 0-0/734003200"
            ),
        )
        assertEquals(-1L, SegmentedDownloader.parseContentRangeTotal(null))
        assertEquals(
            -1L,
            SegmentedDownloader.parseContentRangeTotal("bytes 0-0/*"),
        )
    }

    @Test
    fun `throttled segment reconnects, healthy segment does not`() {
        val remaining = 100L * 1024 * 1024
        // 1 MB in 12s (~85 KB/s): throttled connection, reconnect.
        assertTrue(
            SegmentedDownloader.shouldReconnect(
                1L * 1024 * 1024, 12_000L, remaining,
            )
        )
        // 60 MB in 12s (5 MB/s): healthy, keep going.
        assertFalse(
            SegmentedDownloader.shouldReconnect(
                60L * 1024 * 1024, 12_000L, remaining,
            )
        )
        // Too early to judge.
        assertFalse(
            SegmentedDownloader.shouldReconnect(
                10L * 1024, 2_000L, remaining,
            )
        )
        // Nearly done: not worth reconnecting.
        assertFalse(
            SegmentedDownloader.shouldReconnect(
                1L * 1024 * 1024, 12_000L, 4L * 1024 * 1024,
            )
        )
    }

    // ---- .part identity binding (cross-server mixing) ----

    private val movieUrl =
        "http://server-a.example:8080/movie/user1/pass1/123.mkv"

    @Test
    fun `part identity is a stable hash without credentials`() {
        val identity = SegmentedDownloader.partIdentity(movieUrl)
        assertEquals(identity, SegmentedDownloader.partIdentity(movieUrl))
        assertTrue(identity.matches(Regex("[0-9a-f]{64}")))
        assertFalse(identity.contains("pass1"))
        assertFalse(identity.contains("server-a"))
    }

    @Test
    fun `part identity changes with server, port, stream and type`() {
        val base = SegmentedDownloader.partIdentity(movieUrl)
        // Backup/other server, same title id: must not resume.
        assertFalse(
            base == SegmentedDownloader.partIdentity(
                "http://server-b.example:8080/movie/user1/pass1/123.mkv"
            )
        )
        assertFalse(
            base == SegmentedDownloader.partIdentity(
                "http://server-a.example:9090/movie/user1/pass1/123.mkv"
            )
        )
        assertFalse(
            base == SegmentedDownloader.partIdentity(
                "http://server-a.example:8080/movie/user1/pass1/124.mkv"
            )
        )
        assertFalse(
            base == SegmentedDownloader.partIdentity(
                "http://server-a.example:8080/series/user1/pass1/123.mkv"
            )
        )
        assertFalse(
            base == SegmentedDownloader.partIdentity(
                "https://server-a.example:8080/movie/user1/pass1/123.mkv"
            )
        )
    }

    @Test
    fun `part identity ignores xtream credentials and default port`() {
        // Same server + stream, rotated password: still resumable,
        // and the sidecar hash is not a password verifier.
        assertEquals(
            SegmentedDownloader.partIdentity(movieUrl),
            SegmentedDownloader.partIdentity(
                "http://server-a.example:8080/movie/user2/pass2/123.mkv"
            ),
        )
        // Bare live form /<user>/<pass>/<id>.ts likewise.
        assertEquals(
            SegmentedDownloader.partIdentity(
                "http://server-a.example:8080/user1/pass1/789.ts"
            ),
            SegmentedDownloader.partIdentity(
                "http://server-a.example:8080/user2/pass2/789.ts"
            ),
        )
        assertEquals(
            SegmentedDownloader.partIdentity(
                "http://server-a.example/movie/u/p/123.mkv"
            ),
            SegmentedDownloader.partIdentity(
                "http://server-a.example:80/movie/u/p/123.mkv"
            ),
        )
    }

    @Test
    fun `part identity binds generic url path and query`() {
        val base = SegmentedDownloader.partIdentity(
            "https://cdn.example/media/title.mp4?token=aaa"
        )
        assertFalse(
            base == SegmentedDownloader.partIdentity(
                "https://cdn.example/media/title.mp4?token=bbb"
            )
        )
        assertFalse(
            base == SegmentedDownloader.partIdentity(
                "https://cdn.example/other/title.mp4?token=aaa"
            )
        )
        // Fragment is never sent to the server: ignored.
        assertEquals(
            base,
            SegmentedDownloader.partIdentity(
                "https://cdn.example/media/title.mp4?token=aaa#frag"
            ),
        )
    }

    @Test
    fun `part meta v2 round trips with identity`() {
        val identity = SegmentedDownloader.partIdentity(movieUrl)
        val meta = SegmentedDownloader.PartMeta(
            total = 700_000_000L,
            segments = 4,
            completedSegments = setOf(0, 2),
            identity = identity,
        )
        val encoded = SegmentedDownloader.encodePartMeta(meta)
        assertFalse(encoded.contains("pass1"))
        assertEquals(meta, SegmentedDownloader.decodePartMeta(encoded))
        // Malformed identity / garbage meta proves nothing.
        assertNull(
            SegmentedDownloader.decodePartMeta("v2 100 1 not-a-hash ")
        )
        assertNull(SegmentedDownloader.decodePartMeta("junk"))
        assertNull(SegmentedDownloader.decodePartMeta(null))
    }

    @Test
    fun `legacy v1 part meta decodes but is never reusable`() {
        val legacy = SegmentedDownloader.decodePartMeta("v1 1000 1 ")
        assertEquals("", legacy?.identity)
        assertFalse(
            SegmentedDownloader.isPartReusable(
                legacy, partLength = 500L, total = 1000L, segments = 1,
                identity = SegmentedDownloader.partIdentity(movieUrl),
            )
        )
    }

    @Test
    fun `part reusable only for same identity and layout`() {
        val identity = SegmentedDownloader.partIdentity(movieUrl)
        val otherIdentity = SegmentedDownloader.partIdentity(
            "http://server-b.example:8080/movie/user1/pass1/123.mkv"
        )
        val meta = SegmentedDownloader.PartMeta(
            total = 1000L, segments = 2,
            completedSegments = setOf(0), identity = identity,
        )
        // Same server/layout: resume.
        assertTrue(
            SegmentedDownloader.isPartReusable(
                meta, 1000L, 1000L, 2, identity,
            )
        )
        // Cross-server with identical total/layout: discard —
        // this is the spliced-file bug.
        assertFalse(
            SegmentedDownloader.isPartReusable(
                meta, 1000L, 1000L, 2, otherIdentity,
            )
        )
        // No meta at all: unprovable, discard.
        assertFalse(
            SegmentedDownloader.isPartReusable(
                null, 500L, 1000L, 1, identity,
            )
        )
        // Layout/size drift: discard.
        assertFalse(
            SegmentedDownloader.isPartReusable(
                meta, 1000L, 1000L, 4, identity,
            )
        )
        assertFalse(
            SegmentedDownloader.isPartReusable(
                meta, 1000L, 2000L, 2, identity,
            )
        )
        assertFalse(
            SegmentedDownloader.isPartReusable(
                meta, 1001L, 1000L, 2, identity,
            )
        )
        // Unknown total now: single-stream may continue, a
        // parallel layout may not (ranges unverifiable).
        val single = meta.copy(segments = 1, completedSegments = emptySet())
        assertTrue(
            SegmentedDownloader.isPartReusable(
                single, 500L, -1L, 1, identity,
            )
        )
        assertFalse(
            SegmentedDownloader.isPartReusable(
                meta, 1000L, -1L, 2, identity,
            )
        )
    }

    // ---- download registry lifecycle ----

    @Test
    fun `duplicate registration rejected, conditional unregister`() {
        val id = -9_100_001L
        val first = Job()
        val second = Job()
        try {
            assertTrue(MediaDownloads.tryRegister(id, first))
            // A second writer for the same download is refused.
            assertFalse(MediaDownloads.tryRegister(id, second))
            // The refused job finishing must not unregister the owner.
            MediaDownloads.unregister(id, second)
            assertFalse(MediaDownloads.tryRegister(id, second))
            // Owner completes: a retry may register.
            first.complete()
            MediaDownloads.unregister(id, first)
            assertTrue(MediaDownloads.tryRegister(id, second))
        } finally {
            first.cancel()
            second.cancel()
            MediaDownloads.unregister(id, first)
            MediaDownloads.unregister(id, second)
            MediaDownloads.clearProgress(id)
        }
    }

    @Test
    fun `cancel does not resurrect progress, system stop fails it`() {
        val id = -9_100_002L
        try {
            MediaDownloads.update(
                id, MediaDownloadProgress(state = "running"),
            )
            MediaDownloads.cancel(id)
            assertFalse(id in MediaDownloads.progress.value)
            // The cancelled job's handler must leave it absent.
            MediaDownloads.failIfPresent(id)
            assertFalse(id in MediaDownloads.progress.value)
            // Entry still present (system stop/timeout): failed,
            // not stuck on running.
            MediaDownloads.update(
                id, MediaDownloadProgress(state = "running"),
            )
            MediaDownloads.failIfPresent(id)
            assertEquals(
                "failed", MediaDownloads.progress.value[id]?.state,
            )
        } finally {
            MediaDownloads.clearProgress(id)
        }
    }

    @Test
    fun `stopAll stops queued and running, preserves done`() {
        val queuedId = -9_100_003L
        val runningId = -9_100_004L
        val doneId = -9_100_005L
        val queuedJob = Job()
        val runningJob = Job()
        try {
            assertTrue(MediaDownloads.tryRegister(queuedId, queuedJob))
            assertTrue(MediaDownloads.tryRegister(runningId, runningJob))
            MediaDownloads.update(
                queuedId, MediaDownloadProgress(state = "queued"),
            )
            MediaDownloads.update(
                runningId,
                MediaDownloadProgress(
                    doneBytes = 500L, totalBytes = 1000L,
                    state = "running",
                ),
            )
            MediaDownloads.update(
                doneId,
                MediaDownloadProgress(
                    doneBytes = 1000L, totalBytes = 1000L,
                    state = "done",
                ),
            )
            assertEquals(
                2,
                MediaDownloads.stopAll(
                    listOf(queuedId, runningId, doneId, runningId),
                ),
            )
            assertTrue(queuedJob.isCancelled)
            assertTrue(runningJob.isCancelled)
            // Stopped entries keep progress for Retry resume and
            // are not overwritten by the cancellation handler.
            MediaDownloads.failIfPresent(runningId)
            val stopped = MediaDownloads.progress.value[runningId]
            assertEquals("stopped", stopped?.state)
            assertEquals(500L, stopped?.doneBytes)
            assertEquals(
                "stopped",
                MediaDownloads.progress.value[queuedId]?.state,
            )
            // Completed download untouched.
            assertEquals(
                "done", MediaDownloads.progress.value[doneId]?.state,
            )
            assertFalse(MediaDownloads.isActive(doneId))
        } finally {
            queuedJob.cancel()
            runningJob.cancel()
            MediaDownloads.unregister(queuedId, queuedJob)
            MediaDownloads.unregister(runningId, runningJob)
            MediaDownloads.clearProgress(queuedId)
            MediaDownloads.clearProgress(runningId)
            MediaDownloads.clearProgress(doneId)
        }
    }
}

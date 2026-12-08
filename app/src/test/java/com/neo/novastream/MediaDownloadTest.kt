package com.neo.novastream

import com.neo.novastream.data.SegmentedDownloader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}

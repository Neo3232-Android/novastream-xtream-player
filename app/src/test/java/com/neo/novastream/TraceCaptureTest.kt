package com.neo.novastream

import com.neo.novastream.data.Diagnostics
import com.neo.novastream.data.PerformanceEngine
import com.neo.novastream.data.LocalTimestamp
import com.neo.novastream.data.TraceCapture
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Exact-action trace capture (Mohammed 2027-01-02):
 *  explicit start, worst-frame timeline, redacted fixed
 *  fields, auto-stop, share only by tap (no send path in
 *  the capture itself). */
class TraceCaptureTest {

    @Before
    fun reset() {
        PerformanceEngine.resetForTest()
        Diagnostics.clearForTest()
        TraceCapture.clearForTest()
    }

    private fun frame(
        atMs: Long,
        totalMs: Long,
        screen: String = "home",
        scrolling: Boolean = true,
    ) = TraceCapture.Frame(
        atMs = atMs,
        totalMs = totalMs,
        phasesMs = mapOf(
            "input" to 1L, "anim" to 4L, "layout" to 2L,
            "draw" to 3L, "sync" to 1L, "issue" to 18L,
            "swap" to 1L, "gpu" to 12L, "unknown" to 2L,
        ),
        screen = screen,
        scrolling = scrolling,
        playback = false,
        startup = false,
        posterPending = 3,
        prefetchPending = 2,
        lanes = "prefetch[fly=2 leases=1] effects[fly=1 leases=1]",
    )

    @Test
    fun traceCaptureExactActionWorstFramesAndAutoStop() {
        val start = 1_000_000L
        // Duration clamps to the approved 10-30s window.
        val state = TraceCapture.start(
            durationMs = 60_000L, nowMs = start,
        )
        assertTrue(state.active)
        assertEquals(start + 30_000L, state.endsAtMs)

        TraceCapture.recordFrameForTest(
            frame(atMs = 100, totalMs = 8), nowMs = start + 100,
        )
        TraceCapture.recordFrameForTest(
            frame(atMs = 1_200, totalMs = 64), nowMs = start + 1_200,
        )
        TraceCapture.recordFrameForTest(
            frame(
                atMs = 1_300, totalMs = 40, screen = "see_all",
            ),
            nowMs = start + 1_300,
        )
        TraceCapture.noteJankFrame(isJank = true, scrolling = true)
        TraceCapture.noteJankFrame(isJank = false, scrolling = true)

        // Auto-stop at the deadline even with no new frame.
        val stopped = TraceCapture.tick(nowMs = start + 30_000L)
        assertFalse(stopped.active)
        assertTrue(stopped.hasReport)
        assertEquals(3, stopped.reportFrames)
        assertEquals(64L, stopped.reportWorstMs)

        val report = TraceCapture.lastReport()!!
        assertTrue(report.startsWith(TraceCapture.HEADER))
        assertTrue(report.contains("Worst frames:"))
        assertTrue(report.contains("t=1200ms total=64ms"))
        assertTrue(report.contains("screen=home scrolling=true"))
        assertTrue(report.contains("poster=3/2"))
        assertTrue(report.contains("issue=18"))
        assertTrue(report.contains("gpu=12"))
        assertTrue(report.contains("prefetch[fly=2 leases=1]"))
        assertTrue(report.contains("Timeline (per second):"))
        assertTrue(report.contains("t=1s frames=2"))
        assertTrue(
            report.contains(
                "JankStats expected-duration: frames=2 janky=1",
            ),
        )
        assertTrue(report.contains("Background lanes during trace:"))
        assertTrue(
            report.contains(
                "Nothing was sent automatically.",
            ),
        )
        // Fixed fields only: no content can leak.
        assertFalse(report.contains("http"))
        assertFalse(report.contains("password="))

        // Frames after stop are ignored.
        TraceCapture.recordFrameForTest(
            frame(atMs = 31_000, totalMs = 99),
            nowMs = start + 31_000,
        )
        assertEquals(3, TraceCapture.state.value.reportFrames)
    }

    @Test
    fun traceCaptureStopEarlyKeepsShareableReport() {
        val start = 2_000_000L
        TraceCapture.start(durationMs = 10_000L, nowMs = start)
        TraceCapture.recordFrameForTest(
            frame(atMs = 500, totalMs = 25), nowMs = start + 500,
        )
        val report = TraceCapture.stop(nowMs = start + 2_000L)!!
        assertTrue(report.contains("captured: 2000ms frames=1"))
        assertFalse(TraceCapture.state.value.active)
        // Stop again returns the same shareable report.
        assertEquals(report, TraceCapture.stop())
        TraceCapture.clear()
        assertFalse(TraceCapture.state.value.hasReport)
    }

    @Test
    fun localTimestampUsesDeviceZoneWithNameAndOffset() {
        // 2027-01-02T14:35:13.072Z is 16:35 in Egypt.
        val epochMs = java.time.Instant
            .parse("2027-01-02T14:35:13.072Z")
            .toEpochMilli()
        assertEquals(
            "2027-01-02 16:35:13.072 Africa/Cairo " +
                "(GMT+02:00)",
            LocalTimestamp.format(
                epochMs, ZoneId.of("Africa/Cairo"),
            ),
        )
        // Another country: that device's own zone.
        assertEquals(
            "2027-01-02 09:35:13.072 America/New_York " +
                "(GMT-05:00)",
            LocalTimestamp.format(
                epochMs, ZoneId.of("America/New_York"),
            ),
        )
    }
}

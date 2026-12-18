package com.neo.novastream

import com.neo.novastream.data.PlaybackMediaCache
import com.neo.novastream.player.ExternalSubtitles
import com.neo.novastream.player.PlaybackRecovery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression pins for Mohammed's stall: searched subtitle
 * applied, title played, forward a few seconds, then
 * "stalled — no playable data for 12s after 1 automatic fix".
 */
class PlaybackStabilityTest {

    @Test fun externalSubtitleCuesParseAndShift() {
        val srt = """
            1
            00:00:01,000 --> 00:00:03,000
            First line

            2
            00:00:04,500 --> 00:00:06,000
            Second
            line
        """.trimIndent()
        val cues = ExternalSubtitles.parse(
            srt.toByteArray(Charsets.UTF_8), "srt",
        )
        assertEquals(2, cues.size)
        assertEquals(
            "First line",
            ExternalSubtitles.activeText(cues, 2_000L, 0L),
        )
        assertEquals(
            "",
            ExternalSubtitles.activeText(cues, 3_500L, 0L),
        )
        assertEquals(
            "Second\nline",
            ExternalSubtitles.activeText(cues, 5_000L, 0L),
        )
        // Positive delay = subtitles later.
        assertEquals(
            "First line",
            ExternalSubtitles.activeText(cues, 2_500L, 1_000L),
        )
        assertEquals(
            "",
            ExternalSubtitles.activeText(cues, 2_500L, -1_000L),
        )
    }

    @Test fun externalSubtitleVttAndAssParse() {
        val vtt = """
            WEBVTT

            00:00:01.000 --> 00:00:02.000
            <i>Hello</i>
        """.trimIndent()
        assertEquals(
            "Hello",
            ExternalSubtitles.activeText(
                ExternalSubtitles.parse(
                    vtt.toByteArray(Charsets.UTF_8), "vtt",
                ),
                1_500L, 0L,
            ),
        )
        val ass = """
            [Events]
            Dialogue: 0,0:00:01.00,0:00:02.50,Default,,0,0,0,,{\pos(10,10)}Hi\Nthere
        """.trimIndent()
        assertEquals(
            "Hi\nthere",
            ExternalSubtitles.activeText(
                ExternalSubtitles.parse(
                    ass.toByteArray(Charsets.UTF_8), "ass",
                ),
                1_500L, 0L,
            ),
        )
    }

    @Test fun watchdogProgressSurvivesSeekReset() {
        // Pre-seek peak buffered 120s; seek forward resets
        // buffered to 65s, then bytes arrive: 65s -> 66s is
        // progress even though it is below the old peak.
        assertTrue(
            PlaybackRecovery.bufferingProgress(
                previousBufferedMs = 120_000L,
                bufferedMs = 65_000L,
                previousPositionMs = 60_000L,
                positionMs = 65_000L,
            )
        )
        assertTrue(
            PlaybackRecovery.bufferingProgress(
                previousBufferedMs = 65_000L,
                bufferedMs = 66_000L,
                previousPositionMs = 65_000L,
                positionMs = 65_000L,
            )
        )
        // Slow 4K trickle still counts.
        assertTrue(
            PlaybackRecovery.bufferingProgress(
                previousBufferedMs = 65_000L,
                bufferedMs = 65_100L,
                previousPositionMs = 65_000L,
                positionMs = 65_000L,
            )
        )
        // Truly frozen = no progress.
        assertFalse(
            PlaybackRecovery.bufferingProgress(
                previousBufferedMs = 65_000L,
                bufferedMs = 65_000L,
                previousPositionMs = 65_000L,
                positionMs = 65_000L,
            )
        )
    }

    @Test fun seekToleranceByDistance() {
        assertEquals(
            0L, PlaybackRecovery.seekToleranceMs(300_000L, true),
        )
        assertEquals(
            2_000L,
            PlaybackRecovery.seekToleranceMs(10_000L, false),
        )
        assertEquals(
            3_000L,
            PlaybackRecovery.seekToleranceMs(45_000L, false),
        )
        assertEquals(
            5_000L,
            PlaybackRecovery.seekToleranceMs(600_000L, false),
        )
    }

    @Test fun vodRecoveryRetriesBeforeGivingUp() {
        // The stall screen said "after 1 automatic fix": VOD
        // now retries twice more before any error is shown.
        assertEquals(
            3,
            PlaybackRecovery.maxAttempts(
                canFlipFormat = false, hasBackup = false,
            ),
        )
        assertTrue(
            PlaybackRecovery.stallThresholdMs(1, true) > 12_000L
        )
    }

    @Test fun playbackCacheKeyHidesCredentials() {
        val url =
            "http://srv.example:8080/movie/user/secret/123.mkv"
        val key = PlaybackMediaCache.keyFor(url)
        assertFalse(key.contains("secret"))
        assertFalse(key.contains("user"))
        assertFalse(key.contains("srv.example"))
        assertEquals(key, PlaybackMediaCache.keyFor(url))
        assertTrue(
            key != PlaybackMediaCache.keyFor(
                "http://srv.example:8080/movie/user/secret/124.mkv"
            )
        )
    }
}

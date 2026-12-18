package com.neo.novastream

import androidx.media3.common.PlaybackException
import com.neo.novastream.data.AppLog
import com.neo.novastream.data.CacheBudget
import com.neo.novastream.data.StreamFormat
import com.neo.novastream.player.PlaybackRecovery
import com.neo.novastream.player.PlaybackStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch A: recovery, format memory, subtitles, tracks, stats, cache, logging. */
class BatchATest {

    private val liveHls =
        "http://srv.example:8080/live/user/pass/123.m3u8"
    private val liveTs =
        "http://srv.example:8080/live/user/pass/123.ts"
    private val backupHls =
        "http://backup.example:8080/live/user/pass/123.m3u8"

    // ---- Bounded recovery ----

    @Test fun recoveryStepsAreBoundedAndOrdered() {
        assertEquals(
            listOf(
                PlaybackRecovery.Action.RETRY_SAME,
                PlaybackRecovery.Action.FLIP_FORMAT,
                PlaybackRecovery.Action.TRY_BACKUP,
                PlaybackRecovery.Action.FLIP_FORMAT,
            ),
            PlaybackRecovery.steps(canFlipFormat = true, hasBackup = true),
        )
        assertEquals(
            PlaybackRecovery.Action.GIVE_UP,
            PlaybackRecovery.nextAction(4, true, true),
        )
        assertEquals(
            listOf(
                PlaybackRecovery.Action.RETRY_SAME,
                PlaybackRecovery.Action.RETRY_SAME,
                PlaybackRecovery.Action.TRY_BACKUP,
            ),
            PlaybackRecovery.steps(canFlipFormat = false, hasBackup = true),
        )
        assertEquals(
            listOf(
                PlaybackRecovery.Action.RETRY_SAME,
                PlaybackRecovery.Action.RETRY_SAME,
                PlaybackRecovery.Action.RETRY_SAME,
            ),
            PlaybackRecovery.steps(canFlipFormat = false, hasBackup = false),
        )
        assertEquals(
            PlaybackRecovery.Action.GIVE_UP,
            PlaybackRecovery.nextAction(3, false, false),
        )
    }

    @Test fun backoffAndStallThresholdsAreBounded() {
        assertEquals(2_500L, PlaybackRecovery.backoffMs(0))
        assertEquals(5_000L, PlaybackRecovery.backoffMs(1))
        assertEquals(8_000L, PlaybackRecovery.backoffMs(2))
        assertEquals(8_000L, PlaybackRecovery.backoffMs(99))
        assertEquals(30_000L, PlaybackRecovery.stallThresholdMs(0, false))
        assertEquals(20_000L, PlaybackRecovery.stallThresholdMs(0, true))
        assertEquals(25_000L, PlaybackRecovery.stallThresholdMs(2, true))
        // Progress-aware: bytes arriving = slow, not stalled.
        assertEquals(
            false,
            PlaybackRecovery.stallDeclared(5_000L, 30_000L, 60_000L, 90_000L),
        )
        assertEquals(
            true,
            PlaybackRecovery.stallDeclared(30_000L, 30_000L, 30_000L, 90_000L),
        )
        // Trickle cap still reaches bounded recovery.
        assertEquals(
            true,
            PlaybackRecovery.stallDeclared(0L, 30_000L, 90_000L, 90_000L),
        )
        assertEquals(120_000L, PlaybackRecovery.stallCapMs(0, false))
    }

    // ---- Format flip + per-channel memory ----

    @Test fun flipLiveFormatOnlyFlipsLiveUrls() {
        assertEquals(liveTs, PlaybackRecovery.flipLiveFormat(liveHls))
        assertEquals(liveHls, PlaybackRecovery.flipLiveFormat(liveTs))
        assertEquals(
            "$liveTs?token=abc",
            PlaybackRecovery.flipLiveFormat("$liveHls?token=abc"),
        )
        // VOD file, episode, local and direct URLs never flip.
        assertNull(
            PlaybackRecovery.flipLiveFormat(
                "http://srv.example/movie/user/pass/9.ts"
            )
        )
        assertNull(
            PlaybackRecovery.flipLiveFormat(
                "http://srv.example/series/user/pass/9.mkv"
            )
        )
        assertNull(PlaybackRecovery.flipLiveFormat("file:///data/x.ts"))
        assertEquals(
            liveTs,
            PlaybackRecovery.withLiveFormat(liveHls, StreamFormat.TS),
        )
        assertEquals(
            liveHls,
            PlaybackRecovery.withLiveFormat(liveHls, StreamFormat.HLS),
        )
    }

    @Test fun backupTargetIsOtherServerInCurrentFormat() {
        // Playing flipped TS on primary: backup is tried as TS.
        assertEquals(
            "http://backup.example:8080/live/user/pass/123.ts",
            PlaybackRecovery.backupTarget(liveTs, liveHls, backupHls),
        )
        // Playing backup: other server is the primary again.
        assertEquals(
            liveHls,
            PlaybackRecovery.backupTarget(backupHls, liveHls, backupHls),
        )
        assertNull(PlaybackRecovery.backupTarget(liveHls, liveHls, ""))
        assertNull(
            PlaybackRecovery.backupTarget("file:///x.mkv", "file:///x.mkv", "")
        )
    }

    @Test fun channelFormatMemoryIsBoundedLru() {
        val key = PlaybackRecovery.channelKey(liveHls, "123")
        assertTrue(key.isNotBlank())
        assertFalse(key.contains("srv.example"))
        // Same channel id on another server is a different channel.
        assertTrue(
            key != PlaybackRecovery.channelKey(backupHls, "123")
        )
        var raw = PlaybackRecovery.updateFormatMemory(
            "", key, StreamFormat.TS,
        )
        assertEquals(
            StreamFormat.TS,
            PlaybackRecovery.rememberedFormat(raw, key),
        )
        // Clearing (plays on global setting again) removes it.
        raw = PlaybackRecovery.updateFormatMemory(raw, key, null)
        assertNull(PlaybackRecovery.rememberedFormat(raw, key))
        // Cap: oldest evicted, never unbounded.
        var capped = ""
        repeat(PlaybackRecovery.MAX_REMEMBERED_CHANNELS + 25) { i ->
            capped = PlaybackRecovery.updateFormatMemory(
                capped, "key$i", StreamFormat.TS,
            )
        }
        val entries = PlaybackRecovery.decodeFormatMemory(capped)
        assertEquals(
            PlaybackRecovery.MAX_REMEMBERED_CHANNELS, entries.size,
        )
        assertNull(PlaybackRecovery.rememberedFormat(capped, "key0"))
        assertEquals(
            StreamFormat.TS,
            PlaybackRecovery.rememberedFormat(
                capped,
                "key${PlaybackRecovery.MAX_REMEMBERED_CHANNELS + 24}",
            ),
        )
        // Malformed prefs content never crashes or invents formats.
        assertTrue(
            PlaybackRecovery.decodeFormatMemory("junk;;=HLS;x=NOPE")
                .isEmpty()
        )
    }

    // ---- Real error text ----

    @Test fun realErrorsAreSpecificAndSanitized() {
        val forbidden = PlaybackRecovery.describeError(
            errorCode = PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            httpStatus = 403,
            causeMessage = "403 for http://srv/live/user/secretpass/1.m3u8",
            attemptsMade = 4,
        )
        assertTrue(forbidden.contains("HTTP 403"))
        assertTrue(forbidden.contains("connection"))
        assertTrue(forbidden.contains("tried 4 fixes"))
        assertFalse(forbidden.contains("secretpass"))
        assertFalse(forbidden.contains("http://"))

        assertTrue(
            PlaybackRecovery.describeError(
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                causeName = "UnknownHostException",
            ).contains("didn't resolve")
        )
        assertTrue(
            PlaybackRecovery.describeError(
                PlaybackException.ERROR_CODE_DECODING_FAILED,
            ).contains("decoder can't play")
        )
        assertTrue(
            PlaybackRecovery.describeError(
                PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
                httpStatus = 404,
            ).contains("doesn't exist")
        )
        assertTrue(
            PlaybackRecovery.describeError(
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                isLocal = true,
            ).contains("downloaded file")
        )
        assertTrue(
            PlaybackRecovery.stallError(2, 12_000L)
                .contains("stalled")
        )
    }

    // ---- Max-1 handoff ----

    @Test fun handoffStopsLocalExceptLocalFilesAndCast() {
        assertEquals(
            PlaybackRecovery.Handoff.STOP_LOCAL_FIRST,
            PlaybackRecovery.handoffDecision(liveHls, false),
        )
        assertEquals(
            PlaybackRecovery.Handoff.PROCEED,
            PlaybackRecovery.handoffDecision("file:///data/movie.mkv", false),
        )
        assertEquals(
            PlaybackRecovery.Handoff.BLOCK_CASTING,
            PlaybackRecovery.handoffDecision(liveHls, true),
        )
        // Casting a downloaded file: external/download of the
        // local file holds no account connection.
        assertEquals(
            PlaybackRecovery.Handoff.PROCEED,
            PlaybackRecovery.handoffDecision("file:///data/movie.mkv", true),
        )
    }

    // ---- Subtitle delay ----

    @Test fun subtitleDelayClampsAndLabels() {
        assertEquals(10_000L, PlaybackRecovery.clampSubtitleDelay(99_000L))
        assertEquals(-10_000L, PlaybackRecovery.clampSubtitleDelay(-99_000L))
        assertEquals("0s", PlaybackRecovery.subtitleDelayLabel(0L))
        assertEquals("+0.50s", PlaybackRecovery.subtitleDelayLabel(500L))
        assertEquals("-1.25s", PlaybackRecovery.subtitleDelayLabel(-1_250L))
    }

    // ---- Track labels ----

    @Test fun trackLabelsAreFriendly() {
        assertEquals(
            "Arabic · AAC · 5.1 · 192 kbps",
            PlaybackRecovery.trackLabel(
                label = null,
                languageDisplay = "Arabic",
                languageCode = "ar",
                codecs = "mp4a.40.2",
                channelCount = 6,
                bitrate = 192_000,
                index = 0,
            ),
        )
        assertEquals(
            "English · Dolby Digital+ · Stereo",
            PlaybackRecovery.trackLabel(
                label = "English",
                languageDisplay = "English",
                languageCode = "en",
                codecs = "ec-3",
                channelCount = 2,
                index = 1,
            ),
        )
        assertEquals(
            "Track 3 · SRT",
            PlaybackRecovery.trackLabel(
                label = null,
                languageDisplay = "",
                languageCode = "und",
                codecs = "application/x-subrip",
                index = 2,
            ),
        )
        assertEquals("HEVC", PlaybackRecovery.friendlyCodec("hvc1.2.4"))
        assertEquals("H.264", PlaybackRecovery.friendlyCodec("avc1.640028"))
        assertEquals("7.1", PlaybackRecovery.channelLayout(8))
    }

    // ---- Stats v2 ----

    @Test fun statsLinesOmitUnknownsAndShowRealValues() {
        val lines = PlaybackStats.overlayLines(
            PlaybackStats.Snapshot(
                stateLabel = "Playing",
                formatLabel = "TS",
                serverLabel = "Backup server",
                videoWidth = 1920,
                videoHeight = 1080,
                frameRate = 25f,
                videoBitrateKbps = 8_000,
                videoCodec = "HEVC",
                audioCodec = "AAC",
                audioSampleRate = 48_000,
                audioChannels = 2,
                bufferedAheadMs = 12_500L,
                bufferedPercent = 40,
                bandwidthKbps = 12_500,
                droppedFrames = 3,
                channelNumber = 7,
                recoveryAttempts = 2,
            )
        )
        assertEquals("Playing · TS · Backup server", lines[0])
        assertTrue(lines[1].contains("1920×1080 @ 25fps · HEVC"))
        assertTrue(lines.any { it.contains("Buffer ahead 12.5s (40%)") })
        assertTrue(lines.any { it.contains("net ~12.5 Mbps") })
        assertTrue(lines.any { it.contains("dropped 3") })
        assertTrue(lines.last().contains("CH 7"))
        assertTrue(lines.last().contains("recovered ×2"))

        val sparse = PlaybackStats.overlayLines(
            PlaybackStats.Snapshot(
                stateLabel = "Buffering",
                formatLabel = "HLS",
                serverLabel = "Primary server",
            )
        )
        assertFalse(sparse.any { it.contains("0×0") })
        assertFalse(sparse.any { it.contains("dropped") })
        assertEquals(
            "Downloaded file",
            PlaybackStats.formatLabel("file:///x.mkv", "mkv"),
        )
        assertEquals(
            "Backup server",
            PlaybackStats.serverLabel(backupHls, liveHls),
        )
        assertEquals(
            "Primary server",
            PlaybackStats.serverLabel(liveTs, liveHls),
        )
    }

    // ---- Honest cache ----

    @Test fun cacheBreakdownAndFormattingAreHonest() {
        val breakdown = CacheBudget.Breakdown(
            catalogBytes = 40L * 1024 * 1024,
            posterBytes = 80L * 1024 * 1024,
            trailerBytes = 100L * 1024 * 1024,
            subtitleBytes = 2L * 1024 * 1024,
            otherBytes = 5L * 1024 * 1024,
        )
        // Media clear removes exactly poster+trailer+subtitle.
        assertEquals(
            182L * 1024 * 1024, breakdown.mediaBytes,
        )
        assertEquals(227L * 1024 * 1024, breakdown.totalBytes)
        assertEquals("0 B", CacheBudget.formatBytes(0L))
        assertEquals("512 B", CacheBudget.formatBytes(512L))
        assertEquals("812 KB", CacheBudget.formatBytes(812L * 1024))
        assertEquals(
            "46.2 MB",
            CacheBudget.formatBytes((46.2 * 1024 * 1024).toLong()),
        )
        assertEquals(
            "1.50 GB",
            CacheBudget.formatBytes(1536L * 1024 * 1024),
        )
    }

    // ---- Gated logging ----

    @Test fun loggingRedactsUrlsAndCredentials() {
        val redacted = AppLog.redact(
            "photo https://example.com/a.jpg user:secret@host done"
        )
        assertFalse(redacted.contains("example.com"))
        assertFalse(redacted.contains("secret"))
        assertTrue(redacted.contains("[url]"))
        // Default state is off until init() sees a debug build.
        AppLog.setEnabledForTest(false)
        assertFalse(AppLog.enabled)
    }
}

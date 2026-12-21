package com.neo.novastream

import androidx.media3.common.PlaybackException
import com.neo.novastream.data.PosterDecodeSize
import com.neo.novastream.player.PlaybackRecovery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuditBatch2Test {
    @Test fun delayGateOnlyRendererErrors() {
        assertTrue(PlaybackRecovery.shouldDropDelayForError(PlaybackException.ERROR_CODE_DECODING_FAILED))
        assertTrue(PlaybackRecovery.shouldDropDelayForError(5001))
        assertFalse(PlaybackRecovery.shouldDropDelayForError(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertFalse(PlaybackRecovery.shouldDropDelayForError(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED))
        assertFalse(PlaybackRecovery.shouldDropDelayForError(PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW))
    }

    @Test fun decoderErrorSet() {
        assertTrue(PlaybackRecovery.isDecoderError(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED))
        assertFalse(PlaybackRecovery.isDecoderError(PlaybackException.ERROR_CODE_IO_UNSPECIFIED))
    }

    @Test fun liveLatencyOnlyAdaptiveLive() {
        assertTrue(PlaybackRecovery.shouldApplyLiveLatency(true, "application/x-mpegURL"))
        assertFalse(PlaybackRecovery.shouldApplyLiveLatency(true, "video/mp2t"))
        assertFalse(PlaybackRecovery.shouldApplyLiveLatency(false, "application/x-mpegURL"))
        val low = PlaybackRecovery.liveLatency("LOW")
        val high = PlaybackRecovery.liveLatency("HIGH")
        assertTrue(low.targetOffsetMs < high.targetOffsetMs)
        assertTrue(low.minOffsetMs < low.targetOffsetMs && low.targetOffsetMs < low.maxOffsetMs)
    }

    @Test fun posterDecodeScalesWithDensityAndCaps() {
        val low = PosterDecodeSize.grid(1f, false, false, false)
        val gt6 = PosterDecodeSize.grid(3.25f, false, false, false)
        val huge = PosterDecodeSize.grid(10f, false, false, false)
        assertTrue(gt6.first > low.first)
        assertEquals(300, huge.first)
        assertEquals(300 to 450, gt6)
        assertEquals(180 to 270, PosterDecodeSize.grid(3f, false, false, true))
        assertTrue(PosterDecodeSize.hero(3f, true).first <= 1152)
        assertTrue(PosterDecodeSize.castPhoto(3f, 72f) in 160..320)
    }
}

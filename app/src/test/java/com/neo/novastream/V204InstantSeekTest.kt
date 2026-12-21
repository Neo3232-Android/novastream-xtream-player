package com.neo.novastream

import com.neo.novastream.data.BufferProfile
import com.neo.novastream.data.PlaybackTuning
import com.neo.novastream.player.PlaybackRecovery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class V204InstantSeekTest {
    @Test fun preciseSeekExactInBufferFastOutside() {
        assertEquals(0L, PlaybackRecovery.preciseSeekToleranceMs(750L, true))
        assertEquals(750L, PlaybackRecovery.preciseSeekToleranceMs(750L, false))
        // Watch Together / Skip Intro stay truly exact.
        assertEquals(0L, PlaybackRecovery.preciseSeekToleranceMs(0L, false))
    }

    @Test fun capableDevicesBufferByTime() {
        PlaybackTuning.memoryClassMb = 512
        assertTrue(PlaybackTuning.prioritizeTimeOverSize())
        PlaybackTuning.memoryClassMb = 192
        assertFalse(PlaybackTuning.prioritizeTimeOverSize())
        PlaybackTuning.memoryClassMb = 0
        assertTrue(PlaybackTuning.prioritizeTimeOverSize())
        val d = PlaybackTuning.forProfile(BufferProfile.DEFAULT)
        assertEquals(900, d.bufferForPlaybackAfterRebufferMs)
        assertEquals(90_000, d.maxBufferMs)
    }

    @Test fun structuralGuards() {
        val player = File(
            "src/main/java/com/neo/novastream/player/PlayerScreen.kt"
        ).readText()
        assertTrue(player.contains("prioritizeTimeOverSize()"))
        assertTrue(player.contains("delay(120L)"))
        assertTrue(player.contains("toleranceMs = 0L"))
        // Center toggle: buffering tap is play intent again.
        assertTrue(player.contains("} else if (player.isPlaying) {"))
    }
}

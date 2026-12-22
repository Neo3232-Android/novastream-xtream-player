package com.neo.novastream

import com.neo.novastream.data.BufferProfile
import com.neo.novastream.player.CastGate
import com.neo.novastream.player.CastOwnership
import com.neo.novastream.player.Dlna
import com.neo.novastream.player.PlayerHost
import com.neo.novastream.player.PlaybackRecovery
import com.neo.novastream.player.PlayerHostConfig
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class StructuralPlayerHostCastGateTest {

    private fun config(
        buffer: BufferProfile = BufferProfile.DEFAULT,
    ) = PlayerHostConfig(
        bufferProfile = buffer,
        userAgent = "ua",
        httpHeaders = emptyMap(),
        backgroundAudio = false,
        useDelayProcessor = false,
        useSubtitleDelayRenderer = false,
    )

    @Before
    fun resetGate() = CastGate.resetForTest()

    @After
    fun clearGate() = CastGate.resetForTest()

    @Test
    fun `host reuses same config and releases exactly once`() {
        var created = 0
        var released = 0
        val host = PlayerHost<Any> { released++ }
        val first = host.obtain(config()) { created++; Any() }
        val second = host.obtain(config()) { created++; Any() }
        assertSame(first, second)
        assertEquals(1, created)
        assertTrue(host.isHosted(first))
        host.release()
        host.release()
        assertEquals(1, released)
        assertFalse(host.isHosted(first))
        val third = host.obtain(config()) { created++; Any() }
        assertEquals(2, created)
        assertTrue(host.isHosted(third))
    }

    @Test
    fun `host config change releases old before creating new`() {
        val events = mutableListOf<String>()
        val host = PlayerHost<String> { events += "release:$it" }
        assertEquals("one", host.obtain(config()) { "one" })
        assertEquals(
            "two",
            host.obtain(config(BufferProfile.HIGH)) {
                events += "create:two"
                "two"
            },
        )
        assertEquals(listOf("release:one", "create:two"), events)
    }

    @Test
    fun `host delay instances are stable across titles`() {
        val host = PlayerHost<Any> {}
        val processor = host.audioDelayProcessor
        val holder = host.subtitleDelayHolder
        host.obtain(config()) { Any() }
        host.release()
        host.obtain(config()) { Any() }
        assertSame(processor, host.audioDelayProcessor)
        assertSame(holder, host.subtitleDelayHolder)
    }

    @Test
    fun `cast claim supersedes and stale release cannot free newer`() {
        val first = CastGate.claim(
            CastOwnership.Owner.DLNA, "series|1|0|A",
        )
        val second = CastGate.claim(
            CastOwnership.Owner.CHROMECAST, "series|1|1|B",
        )
        assertFalse(CastGate.isCurrent(first))
        assertTrue(CastGate.isCurrent(second))
        assertFalse(CastGate.release(first))
        assertTrue(CastGate.isCurrent(second))
        assertTrue(CastGate.release(second))
        assertEquals(null, CastGate.currentToken())
    }

    @Test
    fun `local start allows adopts or blocks different title`() {
        assertEquals(
            CastGate.LocalStart.ALLOW,
            CastGate.localStart("movie|1|-1|A"),
        )
        CastGate.claim(
            CastOwnership.Owner.DLNA, "movie|1|-1|A",
        )
        assertEquals(
            CastGate.LocalStart.ADOPT,
            CastGate.localStart("movie|1|-1|A"),
        )
        assertEquals(
            CastGate.LocalStart.BLOCK_DIFFERENT_TITLE,
            CastGate.localStart("movie|2|-1|B"),
        )
        assertEquals(
            CastGate.LocalStart.ADOPT,
            CastGate.localStart(
                "series|1|2|Next", pendingNav = true,
            ),
        )
    }

    @Test
    fun `phone owner never blocks local playback`() {
        CastGate.claim(CastOwnership.Owner.PHONE, "movie|1|-1|A")
        assertEquals(
            CastGate.LocalStart.ALLOW,
            CastGate.localStart("movie|2|-1|B"),
        )
    }

    @Test
    fun `dlna direct fallback never carries credentials`() {
        assertTrue(
            Dlna.urlCarriesCredentials(
                "http://host/live/user/pass/123.ts",
            ),
        )
        assertTrue(
            Dlna.urlCarriesCredentials(
                "http://host/movie/user/pass/123.mp4",
            ),
        )
        assertTrue(
            Dlna.urlCarriesCredentials(
                "http://user:pass@host/video.mp4",
            ),
        )
        assertTrue(
            Dlna.urlCarriesCredentials(
                "http://host/video.mp4?token=secret",
            ),
        )
        assertTrue(Dlna.urlCarriesCredentials("not a url"))
        assertFalse(
            Dlna.urlCarriesCredentials(
                "http://host/public/video.mp4",
            ),
        )
        assertFalse(
            Dlna.urlCarriesCredentials(
                "http://host/hls/channel/index.m3u8",
            ),
        )
    }

    @Test
    fun `playback gates background work and resets reused player`() {
        val vm = source(
            "app/src/main/java/com/neo/novastream/ui/" +
                "AppViewModel.kt",
        )
        assertTrue(vm.contains("!watchingNow && gateAllowed"))
        assertTrue(vm.contains("while (watchingNow ||"))
        assertTrue(vm.contains("awaitBackgroundIdle()"))
        assertTrue(vm.contains("BackgroundWorkGate.canRunNow()"))

        val player = source(
            "feature/player/src/main/java/com/neo/novastream/player/" +
                "PlayerScreen.kt",
        )
        assertTrue(
            player.contains(
                "TrackSelectionParameters.DEFAULT.buildUpon()",
            ),
        )
        assertTrue(player.contains("player.setPlaybackSpeed(if (isLive) 1f else speed)"))
        assertTrue(player.contains("player.volume = 1f"))
        assertTrue(player.contains("if (playerHost == null)"))
        assertTrue(player.contains("CastGate.isCurrent(token)"))
        assertTrue(player.contains("BLOCK_DIFFERENT_TITLE") ||
            player.contains("gateDecision !="))
    }

    @Test
    fun `audio rescue only when selected track cannot play`() {
        fun candidate(
            index: Int,
            supported: Boolean,
            selected: Boolean,
            language: String = "en",
            channels: Int = 6,
            isDefault: Boolean = false,
        ) = PlaybackRecovery.AudioCandidate(
            index, supported, selected, language, channels,
            isDefault,
        )
        assertEquals(
            -1,
            PlaybackRecovery.audioRescueIndex(
                listOf(candidate(0, true, true)), "en",
            ),
        )
        assertEquals(
            1,
            PlaybackRecovery.audioRescueIndex(
                listOf(
                    candidate(0, false, true),
                    candidate(1, true, false, channels = 2),
                ),
                "en",
            ),
        )
        assertEquals(
            -1,
            PlaybackRecovery.audioRescueIndex(
                listOf(candidate(0, false, true)), "en",
            ),
        )
    }

    private fun source(path: String): String {
        val candidates = listOf(
            File(path),
            File("../$path"),
            File("../../$path"),
        )
        return candidates.first { it.exists() }.readText()
    }
}

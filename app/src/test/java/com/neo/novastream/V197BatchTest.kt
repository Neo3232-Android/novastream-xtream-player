package com.neo.novastream

import com.neo.novastream.data.BufferProfile
import com.neo.novastream.data.PlaybackTuning
import com.neo.novastream.player.PlaybackRecovery
import com.neo.novastream.player.PlayerSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class V197BatchTest {
    @Test fun endedDecisionRecoversLiveAndTruncated() {
        assertEquals(
            PlaybackRecovery.EndedDecision.RECOVER,
            PlaybackRecovery.endedDecision(true, false, 0, 0),
        )
        assertEquals(
            PlaybackRecovery.EndedDecision.RECOVER,
            PlaybackRecovery.endedDecision(false, false, 60_000, 3_600_000),
        )
        assertEquals(
            PlaybackRecovery.EndedDecision.COMPLETE,
            PlaybackRecovery.endedDecision(false, false, 3_590_000, 3_600_000),
        )
    }

    @Test fun bufferedDecreaseIsNotProgress() {
        assertFalse(
            PlaybackRecovery.bufferingProgress(120_000, 119_000, 60_000, 60_000)
        )
        assertTrue(
            PlaybackRecovery.bufferingProgress(120_000, 120_100, 60_000, 60_000)
        )
    }

    @Test fun bufferByteCapsAndSessionScopeType() {
        assertEquals(256 * 1024 * 1024,
            PlaybackTuning.forProfile(BufferProfile.DEFAULT).targetBufferBytes)
        assertFalse(
            PlayerSession.scopeKey("", "42", "X", "LIVE") ==
                PlayerSession.scopeKey("", "42", "X", "VOD")
        )
    }

    @Test fun structuralGuards() {
        fun src(path: String) = File("src/main/java/$path").readText()
        // Components.kt split (audit J): guard the package.
        val components = File("../ui/src/main/java/com/neo/novastream/ui")
            .listFiles { f -> f.extension == "kt" }
            .orEmpty().sortedBy { it.name }
            .joinToString("\n") { it.readText() }
        assertTrue(components.contains("pressFirst"))
        assertTrue(components.contains("firstPress"))
        val vm = src("com/neo/novastream/ui/AppViewModel.kt")
        assertTrue(vm.contains("val proof = scope in browsedSinceRefreshScopes"))
        assertFalse(vm.contains("lastCatalogBrowsedScope == scope\n        if (!proof)"))
        assertTrue(vm.contains("cachedStampBaseline"))
        val screens = src("com/neo/novastream/ui/Screens.kt")
        assertTrue(screens.contains("Section.HOME, Section.VOD"))
        val player = File("../feature/player/src/main/java/com/neo/novastream/player/PlayerScreen.kt").readText()
        assertTrue(player.contains("exact = true"))
        assertTrue(player.contains("player.playWhenReady"))
    }
}

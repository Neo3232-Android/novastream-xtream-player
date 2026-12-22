package com.neo.novastream

import com.neo.novastream.data.DownloadEntry
import com.neo.novastream.data.DownloadPacks
import com.neo.novastream.data.Episode
import com.neo.novastream.player.PlaybackIntelligence
import com.neo.novastream.player.PlayerSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V226ImprovementsTest {
    private fun ep(n: Int, season: Int = 1) =
        Episode(id = "s${season}e$n", title = "Episode $n", season = season, episodeNum = n)

    @Test fun episodePackSelections() {
        val episodes = (1..8).map { ep(it) } + ep(1, 2)
        assertEquals(listOf(3, 4, 5), DownloadPacks.select(
            DownloadPacks.Kind.NEXT_3, episodes, 1, emptySet()).map { it.episodeNum })
        assertEquals(listOf(3, 4, 5, 6, 7), DownloadPacks.select(
            DownloadPacks.Kind.NEXT_5, episodes, 1, emptySet()).map { it.episodeNum })
        assertEquals(7, DownloadPacks.select(
            DownloadPacks.Kind.REST_OF_SEASON, episodes, 1, emptySet()).size)
        assertEquals(7, DownloadPacks.select(
            DownloadPacks.Kind.UNWATCHED, episodes, 0, setOf("s1e1", "s1e2")).size)
    }

    @Test fun exactOfflineResumeFreshnessAndFinished() {
        val entry = DownloadEntry(
            downloadId = -1, title = "Show", fileName = "show.mkv",
            resumePositionMs = 90_000, resumeDurationMs = 100_000,
            resumeUpdatedAt = 200,
        )
        assertEquals(90_000, DownloadPacks.resumeFor(entry, 10_000, 100))
        assertEquals(10_000, DownloadPacks.resumeFor(entry, 10_000, 300))
        assertEquals(0, DownloadPacks.resumeFor(
            entry.copy(resumePositionMs = 99_000), 0, 0))
        assertTrue(DownloadPacks.finished(96_000, 100_000))
        assertFalse(DownloadPacks.finished(90_000, 100_000))
    }

    @Test fun zapCoalescingFirstInstantRapidSettles() {
        assertTrue(PlaybackIntelligence.zap(0, 1_000, 0, 1).loadNow)
        val rapid = PlaybackIntelligence.zap(1_000, 1_200, 1, 1)
        assertFalse(rapid.loadNow)
        assertEquals(2, rapid.accumulatedDelta)
        assertEquals(300, rapid.settleMs)
        assertTrue(PlaybackIntelligence.zap(1_000, 2_000, 0, -1).loadNow)
    }

    @Test fun subtitleAutoDefaultsArabic() {
        assertEquals("ar", PlayerSession.effectiveSubtitleLanguage("", ""))
        assertEquals("en", PlayerSession.effectiveSubtitleLanguage("", "en"))
        assertEquals("fr", PlayerSession.effectiveSubtitleLanguage("fr", "en"))
    }

    @Test fun serverMemoryHashedKeyOnly() {
        val raw = PlaybackIntelligence.updateServerMemory("", "abc123", true)
        assertTrue(PlaybackIntelligence.prefersBackup(raw, "abc123"))
        assertFalse(raw.contains("http"))
    }
}

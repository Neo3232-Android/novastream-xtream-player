package com.neo.novastream

import com.neo.novastream.data.ContinueItem
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.Episode
import com.neo.novastream.data.HistoryItem
import com.neo.novastream.data.SeriesPlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v1.2.20: series-detail Play / Resume target selection. */
class SeriesPlayTest {

    private fun ep(id: String, season: Int, num: Int) =
        Episode(id = id, title = "Ep $num", season = season, episodeNum = num)

    private val episodes = listOf(
        ep("e3", 1, 3), ep("e1", 1, 1), ep("e2", 1, 2), ep("e4", 2, 1),
    )

    private fun history(
        name: String,
        profileId: String = "p1",
        finished: Boolean? = null,
        positionMs: Long = 0L,
        durationMs: Long = 0L,
        watchedAt: Long = 0L,
    ) = HistoryItem(
        profileId = profileId, type = ContentType.SERIES,
        itemId = "s1", name = name,
        finished = finished, positionMs = positionMs,
        durationMs = durationMs, watchedAt = watchedAt,
    )

    private fun cont(
        episodeId: String,
        positionMs: Long,
        updatedAt: Long = 1L,
        durationMs: Long = 3_600_000L,
        profileId: String = "p1",
    ) = ContinueItem(
        profileId = profileId, key = "SERIES_s1_$episodeId",
        title = "Show", type = ContentType.SERIES, itemId = "s1",
        episodeId = episodeId, positionMs = positionMs,
        durationMs = durationMs, updatedAt = updatedAt,
    )

    @Test
    fun freshSeriesPlaysS1E1() {
        val target = SeriesPlay.target("s1", "p1", episodes, emptyList(), emptyList())
        assertEquals("e1", target?.episode?.id)
        assertEquals(0L, target?.resumePositionMs)
        assertEquals("Play S1 E1", target?.label())
    }

    @Test
    fun firstUnwatchedAfterHistory() {
        val target = SeriesPlay.target(
            "s1", "p1", episodes, emptyList(),
            listOf(
                history("Show — S1 E1 Ep 1"),
                history("Show — S1 E2 Ep 2"),
            ),
        )
        assertEquals("e3", target?.episode?.id)
        assertEquals("Play S1 E3", target?.label())
    }

    @Test
    fun resumeLatestInProgressWithPosition() {
        val target = SeriesPlay.target(
            "s1", "p1", episodes,
            listOf(
                cont("e1", positionMs = 600_000, updatedAt = 10),
                cont("e2", positionMs = 1_450_000, updatedAt = 20),
            ),
            listOf(history("Show — S1 E1 Ep 1")),
        )
        assertEquals("e2", target?.episode?.id)
        assertEquals(1_450_000L, target?.resumePositionMs)
        assertEquals("Resume S1 E2 · 24:10", target?.label())
    }

    @Test
    fun finishedOrOtherProfileResumeIgnored() {
        val target = SeriesPlay.target(
            "s1", "p1", episodes,
            listOf(
                cont("e2", positionMs = 3_590_000, updatedAt = 30),
                cont("e3", positionMs = 600_000, updatedAt = 40, profileId = "p2"),
            ),
            listOf(history("Show — S1 E1 Ep 1")),
        )
        assertEquals("e2", target?.episode?.id)
        assertEquals(0L, target?.resumePositionMs)
    }

    @Test
    fun singleSeasonLabels() {
        val oneSeason = listOf(ep("e2", 1, 2), ep("e1", 1, 1), ep("e3", 1, 3))
        // First time, one season: just "Play".
        val fresh = SeriesPlay.target("s1", "p1", oneSeason, emptyList(), emptyList())
        assertEquals("Play", fresh?.label())
        // Later unwatched: episode number, no redundant season.
        val next = SeriesPlay.target(
            "s1", "p1", oneSeason, emptyList(),
            listOf(history("Show — S1 E1 x"), history("Show — S1 E2 x")),
        )
        assertEquals("Play E3", next?.label())
        // Resume one season: episode number only, no season.
        val resume = SeriesPlay.target(
            "s1", "p1", oneSeason,
            listOf(cont("e2", positionMs = 600_000)),
            emptyList(),
        )
        assertEquals("Resume E2 · 10:00", resume?.label())
    }

    @Test
    fun startedUnfinishedResumesSameEpisodeNotNext() {
        // v1.2.40: history is recorded at playback start; with no
        // Continue entry the button must still say Resume for the
        // same episode, not Play the next one.
        val target = SeriesPlay.target(
            "s1", "p1", episodes, emptyList(),
            listOf(
                history(
                    "Show — S1 E1 Ep 1", finished = false,
                    positionMs = 548_000, durationMs = 1_440_000,
                    watchedAt = 100,
                ),
            ),
        )
        assertEquals("e1", target?.episode?.id)
        assertEquals(548_000L, target?.resumePositionMs)
        assertEquals("Resume S1 E1 · 9:08", target?.label())
    }

    @Test
    fun finishedEpisodeAdvancesToNext() {
        val target = SeriesPlay.target(
            "s1", "p1", episodes, emptyList(),
            listOf(
                history(
                    "Show — S1 E1 Ep 1", finished = true,
                    positionMs = 1_440_000, durationMs = 1_440_000,
                    watchedAt = 100,
                ),
            ),
        )
        assertEquals("e2", target?.episode?.id)
        assertEquals("Play S1 E2", target?.label())
    }

    @Test
    fun singleSeasonUnfinishedResumeLabel() {
        val oneSeason = listOf(ep("e2", 1, 2), ep("e1", 1, 1), ep("e3", 1, 3))
        val target = SeriesPlay.target(
            "s1", "p1", oneSeason, emptyList(),
            listOf(
                history(
                    "Show — S1 E2 Ep 2", finished = false,
                    positionMs = 600_000, durationMs = 0L, watchedAt = 100,
                ),
            ),
        )
        assertEquals("e2", target?.episode?.id)
        assertEquals("Resume E2 · 10:00", target?.label())
    }

    @Test
    fun allWatchedRestartsAtFirstAndEmptyIsNull() {
        val target = SeriesPlay.target(
            "s1", "p1", episodes, emptyList(),
            listOf(
                history("Show — S1 E1 x"), history("Show — S1 E2 x"),
                history("Show — S1 E3 x"), history("Show — S2 E1 x"),
            ),
        )
        assertEquals("e1", target?.episode?.id)
        assertNull(SeriesPlay.target("s1", "p1", emptyList(), emptyList(), emptyList()))
    }
}

package com.neo.novastream

import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.ContinueItem
import com.neo.novastream.data.HistoryItem
import org.junit.Assert.assertEquals
import org.junit.Test

/** v1.2.156: Continue/Recently dedupe + aspect tap cycle. */
class PlayerHomeFixesTest {

    private fun cont(
        key: String,
        itemId: String,
        episodeId: String,
        updatedAt: Long,
        type: ContentType = ContentType.SERIES,
        profileId: String = "p",
    ) = ContinueItem(
        profileId = profileId,
        key = key,
        title = "Breaking Bad — $episodeId",
        type = type,
        itemId = itemId,
        episodeId = episodeId,
        updatedAt = updatedAt,
    )

    @Test
    fun continueKeepsLatestEpisodePerSeries() {
        val e2 = cont("SERIES_bb_e2", "bb", "e2", updatedAt = 200)
        val movie = cont(
            "VOD_m1_", "m1", "", updatedAt = 150,
            type = ContentType.VOD,
        )
        val e1 = cont("SERIES_bb_e1", "bb", "e1", updatedAt = 100)
        assertEquals(
            listOf(e2, movie),
            CatalogQuery.dedupeContinueLatest(listOf(e2, movie, e1)),
        )
        // Order in storage does not matter: latest updatedAt wins.
        assertEquals(
            listOf(movie, e2),
            CatalogQuery.dedupeContinueLatest(listOf(e1, movie, e2)),
        )
        // Different series / profiles never collapse; blank ids
        // and non-series rows pass through untouched.
        val other = cont("SERIES_ww_e1", "ww", "e1", updatedAt = 300)
        val otherProfile = cont(
            "SERIES_bb_e1", "bb", "e1", updatedAt = 400,
            profileId = "q",
        )
        val blank = cont("SERIES__e9", "", "e9", updatedAt = 500)
        assertEquals(
            listOf(other, otherProfile, blank, e2),
            CatalogQuery.dedupeContinueLatest(
                listOf(other, otherProfile, blank, e2, e1),
            ),
        )
    }

    @Test
    fun removingVisibleSeriesCardRemovesHiddenSiblings() {
        val e2 = cont("SERIES_bb_e2", "bb", "e2", updatedAt = 200)
        val e1 = cont("SERIES_bb_e1", "bb", "e1", updatedAt = 100)
        val movie = cont(
            "VOD_m1_", "m1", "", updatedAt = 150,
            type = ContentType.VOD,
        )
        assertEquals(
            listOf(movie),
            CatalogQuery.removeContinueEntry(
                listOf(e2, movie, e1), e2,
            ),
        )
    }

    @Test
    fun historyKeepsLatestEpisodePerTitle() {
        val e2 = HistoryItem(
            "p", ContentType.SERIES, "bb", "Breaking Bad — S1 E2",
            watchedAt = 200,
        )
        val e1 = HistoryItem(
            "p", ContentType.SERIES, "bb", "Breaking Bad — S1 E1",
            watchedAt = 100,
        )
        val movie = HistoryItem(
            "p", ContentType.VOD, "m1", "Movie", watchedAt = 150,
        )
        assertEquals(
            listOf(e2, movie),
            CatalogQuery.dedupeHistoryLatest(listOf(e2, movie, e1)),
        )
    }

    @Test
    fun aspectTapCyclesFitFillZoom() {
        // Media3 resize modes: FIT=0, FILL=3, ZOOM=4.
        assertEquals(3, CatalogQuery.nextAspectMode(0))
        assertEquals(4, CatalogQuery.nextAspectMode(3))
        assertEquals(0, CatalogQuery.nextAspectMode(4))
        // Legacy fixed-width/height modes cycle back to Fit.
        assertEquals(0, CatalogQuery.nextAspectMode(1))
        assertEquals(0, CatalogQuery.nextAspectMode(2))
        assertEquals("Fit", CatalogQuery.aspectModeLabel(0).first)
        assertEquals("Fill", CatalogQuery.aspectModeLabel(3).first)
        assertEquals("Zoom", CatalogQuery.aspectModeLabel(4).first)
    }
}

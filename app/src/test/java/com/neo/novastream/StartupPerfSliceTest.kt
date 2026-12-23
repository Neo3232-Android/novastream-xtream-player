package com.neo.novastream

import com.neo.novastream.data.ContinueItem
import com.neo.novastream.data.HistoryItem
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.TmdbImageUrl
import com.neo.novastream.data.Updater
import com.neo.novastream.ui.ProgressState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Audit items 2/3/9 + Home isolation: behavioral tests for the
 * pure decisions (grid poster size, updater resume ranges,
 * GitHub rate-limit horizon, current UA, Home progress ticks).
 */
class StartupPerfSliceTest {

    @Test
    fun gridPostersUseW342HeroSizesUntouchedByHelperScope() {
        assertEquals(
            "https://image.tmdb.org/t/p/w342/abc.jpg",
            TmdbImageUrl.gridUrl(
                "https://image.tmdb.org/t/p/w500/abc.jpg",
            ),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w342/abc.jpg",
            TmdbImageUrl.gridUrl(
                "https://image.tmdb.org/t/p/w1280/abc.jpg",
            ),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w342/abc.jpg",
            TmdbImageUrl.gridUrl(
                "https://image.tmdb.org/t/p/original/abc.jpg",
            ),
        )
        // Already small / face crop / non-TMDB pass through.
        assertEquals(
            "https://image.tmdb.org/t/p/w185/abc.jpg",
            TmdbImageUrl.gridUrl(
                "https://image.tmdb.org/t/p/w185/abc.jpg",
            ),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w276_and_h350_face/a.jpg",
            TmdbImageUrl.gridUrl(
                "https://image.tmdb.org/t/p/w276_and_h350_face/a.jpg",
            ),
        )
        assertEquals(
            "https://provider.example/poster.jpg",
            TmdbImageUrl.gridUrl("https://provider.example/poster.jpg"),
        )
        assertEquals("", TmdbImageUrl.gridUrl(""))
    }

    @Test
    fun resumeRangeContinuesFromDiskBytes() {
        val range = 1000L..1999L
        assertEquals(range, Updater.resumeRange(range, 0L))
        assertEquals(1400L..1999L, Updater.resumeRange(range, 400L))
        assertNull(Updater.resumeRange(range, 1000L))
        // Oversized/corrupt segment restarts whole.
        assertEquals(range, Updater.resumeRange(range, 5000L))
    }

    @Test
    fun rateLimitHorizonFromGitHubHeaders() {
        val now = 1_700_000_000_000L
        // 403 + remaining 0 + reset 10 min ahead.
        assertEquals(
            now + 600_000L,
            Updater.rateLimitedUntilMs(
                403, "0", ((now + 600_000L) / 1000L).toString(),
                null, now,
            ),
        )
        // Retry-After wins on secondary limits.
        assertEquals(
            now + 120_000L,
            Updater.rateLimitedUntilMs(429, null, null, "120", now),
        )
        // Ordinary 403 / success / past reset: not limited.
        assertEquals(
            0L,
            Updater.rateLimitedUntilMs(403, "41", "9999999999", null, now),
        )
        assertEquals(
            0L,
            Updater.rateLimitedUntilMs(200, "0", "9999999999", null, now),
        )
        assertEquals(
            0L,
            Updater.rateLimitedUntilMs(
                403, "0", ((now - 1000L) / 1000L).toString(), null, now,
            ),
        )
        // Bogus far-future reset capped at +2h.
        assertEquals(
            now + 2 * 3600_000L,
            Updater.rateLimitedUntilMs(
                403, "0", "9999999999", null, now,
            ),
        )
    }

    @Test
    fun userAgentCarriesCurrentVersion() {
        assertTrue(
            Updater.userAgent("1.2.228")
                .startsWith("Streamora/1.2.228 ("),
        )
        assertTrue(
            Updater.userAgent("v1.2.228")
                .startsWith("Streamora/1.2.228 ("),
        )
        // No version known yet: descriptive, never stale.
        assertTrue(
            Updater.userAgent("").startsWith("Streamora ("),
        )
    }

    @Test
    fun homeProgressTicksInsideBucketAreIsolated() {
        val history = listOf(
            HistoryItem(
                profileId = "p", type = ContentType.VOD,
                itemId = "1", name = "A", watchedAt = 10L,
            ),
        )
        fun state(positionMs: Long, hist: List<HistoryItem> = history) =
            ProgressState(
                history = hist,
                continueWatching = listOf(
                    ContinueItem(
                        profileId = "p", key = "k", title = "A",
                        type = ContentType.VOD, itemId = "1",
                        positionMs = positionMs,
                        durationMs = 3_600_000L,
                    ),
                ),
            )
        // 5s tick inside the same 1% bucket: no Home change.
        assertTrue(state(600_000L).sameForHome(state(605_000L)))
        // Crossing a bucket, or new history: Home updates.
        assertFalse(state(600_000L).sameForHome(state(700_000L)))
        assertFalse(
            state(600_000L).sameForHome(
                state(605_000L, history + history.first()),
            ),
        )
        // Different title at same position: Home updates.
        val other = state(600_000L).copy(
            continueWatching = listOf(
                state(600_000L).continueWatching.first()
                    .copy(itemId = "2", key = "k2"),
            ),
        )
        assertFalse(state(600_000L).sameForHome(other))
    }
}

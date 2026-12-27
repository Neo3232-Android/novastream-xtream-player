package com.neo.novastream

import com.neo.novastream.data.BackgroundWorkGate
import com.neo.novastream.data.CanonicalId
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.2.308 heavy-scroll stutter fix guards. */
class ScrollStutter308Test {
    private fun read(path: String): String =
        listOf(File(path), File("../$path"))
            .first { it.exists() }.readText()

    @Test
    fun gateNeverRunsWhileScrolling() {
        assertFalse(
            BackgroundWorkGate.canRun(
                nowMs = 1_000_000L,
                scrollingNow = true,
                lastScrollActivityMs = 0L,
                posterPending = 0,
                lastPosterActivityMs = 0L,
            ),
        )
        assertTrue(
            BackgroundWorkGate.canRun(
                nowMs = 1_000_000L,
                scrollingNow = false,
                lastScrollActivityMs = 0L,
                posterPending = 0,
                lastPosterActivityMs = 0L,
            ),
        )
        val gate = read(
            "data/src/main/java/com/neo/novastream/data/" +
                "PosterLoads.kt",
        )
        assertTrue(gate.contains("awaitIdleStrict"))
        // Memory hits must not wake the waiter herd.
        assertTrue(
            gate.contains("remaining == 0 && !memoryCacheHit"),
        )
    }

    @Test
    fun canonicalIdManualCheckMatchesOldRegex() {
        assertTrue(CanonicalId.isValid("imdb:tt0903747"))
        assertTrue(CanonicalId.isValid("imdb:tt1234567890"))
        assertFalse(CanonicalId.isValid("imdb:tt123456"))
        assertFalse(CanonicalId.isValid("imdb:tt12345678901"))
        assertTrue(CanonicalId.isValid("tmdb:movie:1396"))
        assertTrue(CanonicalId.isValid("tmdb:tv:1396"))
        assertTrue(CanonicalId.isValid("tmdb:1396"))
        assertFalse(CanonicalId.isValid("tmdb:movie:0"))
        assertFalse(CanonicalId.isValid("tmdb:movie:01396"))
        assertFalse(CanonicalId.isValid("tmdb:"))
        assertFalse(CanonicalId.isValid(""))
    }

    @Test
    fun composeRootVotesFrameRate() {
        val screens = read(
            "app/src/main/java/com/neo/novastream/ui/" +
                "Screens.kt",
        )
        assertTrue(screens.contains("preferredFrameRate(90f)"))
        assertTrue(screens.contains("preferredFrameRate(60f)"))
        assertTrue(screens.contains("FrameRateCategory.High"))
    }

    @Test
    fun searchAndDownloadsHaveEntranceGate() {
        val search = read(
            "app/src/main/java/com/neo/novastream/ui/" +
                "SearchScreen.kt",
        )
        assertTrue(search.contains("searchVisibleKeys"))
        assertTrue(search.contains("LazyLayoutCacheWindow"))
        val downloads = read(
            "app/src/main/java/com/neo/novastream/ui/" +
                "DownloadsScreen.kt",
        )
        assertTrue(downloads.contains("downloadsVisibleKeys"))
        assertTrue(downloads.contains("LazyLayoutCacheWindow"))
    }
}

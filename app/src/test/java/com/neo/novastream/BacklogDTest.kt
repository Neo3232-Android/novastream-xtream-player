package com.neo.novastream

import com.neo.novastream.data.BoundedLruCache
import com.neo.novastream.data.trimStringCache
import com.neo.novastream.player.PlayerSession
import com.neo.novastream.ui.NovaColors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Backlog D (app remainder): bounded backdrop cache and player
 *  episode-session preserve. The theme/contrast tests moved with
 *  Theme.kt to :ui (BacklogDThemeTest) in the feature-modules
 *  batch, since they use Theme-internal helpers. */
class BacklogDTest {

    @After
    fun restore() {
        NovaColors.applyTheme("indigo", "Nova")
        PlayerSession.clear()
    }

    // ---- bounded backdrop cache ----

    @Test
    fun boundedCacheEvictsEldestByCountAndBytes() {
        val byCount = BoundedLruCache<String, Int>(maxEntries = 2, maxBytes = 1_000) { 1L }
        byCount.put("a", 1); byCount.put("b", 2); byCount.put("c", 3)
        assertNull(byCount.get("a"))
        assertEquals(2, byCount.size)

        // get() promotes: b is now eldest, so d evicts b, not c.
        byCount.get("c"); byCount.put("d", 4)
        assertNull(byCount.get("b"))
        assertEquals(3, byCount.get("c"))

        val byBytes = BoundedLruCache<String, Long>(maxEntries = 10, maxBytes = 10) { it }
        byBytes.put("a", 6); byBytes.put("b", 6)
        assertNull(byBytes.get("a"))
        assertTrue(byBytes.byteSize <= 10)

        // Oversized single value is never cached.
        byBytes.put("huge", 11)
        assertNull(byBytes.get("huge"))

        // Replacing a key does not double-count bytes.
        byBytes.put("b", 4)
        assertEquals(4L, byBytes.byteSize)
    }

    @Test
    fun trimStringCacheDropsOldestMissesFirst() {
        val entries = linkedMapOf(
            "hit1" to "https://x/1\n",
            "miss1" to "!100",
            "hit2" to "https://x/2\n",
            "miss2" to "!101",
            "hit3" to "https://x/3\n",
        )
        assertEquals(
            listOf("hit1", "hit2", "hit3"),
            trimStringCache(entries, 3).keys.toList(),
        )
        assertEquals(
            listOf("hit2", "hit3"),
            trimStringCache(entries, 2).keys.toList(),
        )
        assertEquals(entries, trimStringCache(entries, 5))
        assertTrue(trimStringCache(entries, 0).isEmpty())
    }

    // ---- player episode session ----

    @Test
    fun playerSessionPreservesWithinSeriesOnly() {
        PlayerSession.clear()
        val scope = PlayerSession.scopeKey("series-1", "series-1", "Show — S1 E1")
        PlayerSession.update(scope) {
            it.copy(
                speed = 1.5f, resizeMode = 2, subtitleSizeSp = 24,
                subtitleDelayMs = 500L, subtitleLanguage = "ar",
                audioTrackLanguage = "en", subtitleTrackLanguage = "ar",
            )
        }
        // Next episode: same series scope, everything preserved.
        val next = PlayerSession.forScope(
            PlayerSession.scopeKey("series-1", "series-1", "Show — S1 E2")
        )
        assertEquals(1.5f, next.speed)
        assertEquals(2, next.resizeMode)
        assertEquals(24, next.subtitleSizeSp)
        assertEquals(500L, next.subtitleDelayMs)
        assertEquals("en", next.audioTrackLanguage)
        assertEquals("ar", next.subtitleTrackLanguage)

        // Different title: defaults, no leak.
        val other = PlayerSession.forScope(
            PlayerSession.scopeKey("", "movie-9", "Some Movie")
        )
        assertEquals(1f, other.speed)
        assertEquals(0, other.subtitleSizeSp)
        assertEquals("", other.audioTrackLanguage)
    }

    @Test
    fun trackLanguageMatchingUsesPrimarySubtag() {
        val languages = listOf("en-US", null, "ar", "und")
        assertEquals(0, PlayerSession.matchTrackLanguage(languages, "en"))
        assertEquals(2, PlayerSession.matchTrackLanguage(languages, "AR-eg"))
        assertEquals(-1, PlayerSession.matchTrackLanguage(languages, "fr"))
        assertEquals(-1, PlayerSession.matchTrackLanguage(languages, ""))
        assertEquals(-1, PlayerSession.matchTrackLanguage(languages, "und"))
    }
}

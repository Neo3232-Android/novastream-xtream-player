package com.neo.novastream

import androidx.compose.ui.graphics.Color
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.BoundedLruCache
import com.neo.novastream.data.trimStringCache
import com.neo.novastream.player.PlayerSession
import com.neo.novastream.ui.NovaColors
import com.neo.novastream.ui.accentColor
import com.neo.novastream.ui.contrastRatio
import com.neo.novastream.ui.readableOn
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Backlog D: light pack, AMOLED, bounded backdrop cache,
 *  player episode-session preserve, contrast, pack scope. */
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

    // ---- theme pack scope: subtle surfaces only ----

    @Test
    fun packDoesNotTintBackgroundTextOrBackdrop() {
        NovaColors.applyPack("Nova")
        val novaBackdrop = NovaColors.backdropGradient
        val novaLightBackdrop = NovaColors.lightBackdropGradient
        for (pack in AppSettings.THEME_PACKS) {
            NovaColors.applyPack(pack)
            // Background + text neutral in every pack.
            assertEquals(Color(0xFF05050A), NovaColors.Ink)
            assertEquals(Color(0xFF0B0B16), NovaColors.InkRaised)
            assertEquals(Color(0xFFC9C9DC), NovaColors.TextSecondary)
            assertEquals(Color(0xFFA7A7BE), NovaColors.TextTertiary)
            assertEquals(Color(0xFFF6F6FB), NovaColors.lightBackground)
            // Backdrop gradients identical to Nova (no wash).
            assertEquals(novaBackdrop, NovaColors.backdropGradient)
            assertEquals(novaLightBackdrop, NovaColors.lightBackdropGradient)
        }
        // But card surfaces still carry the pack, distinctly.
        val cards = AppSettings.THEME_PACKS.map { pack ->
            NovaColors.applyPack(pack)
            NovaColors.InkCard
        }
        assertEquals(cards.size, cards.distinct().size)
    }

    @Test
    fun amoledIsTrueBlackAndReversible() {
        NovaColors.applyPack("Emerald", amoled = true)
        assertEquals(Color.Black, NovaColors.Ink)
        assertEquals(Color.Black, NovaColors.InkRaised)
        assertEquals(Color(0xFF050505), NovaColors.InkCard)
        // Back to the exact non-AMOLED pack palette.
        NovaColors.applyPack("Emerald", amoled = false)
        assertEquals(Color(0xFF0A2018), NovaColors.InkCard)
        assertEquals(Color(0xFF05050A), NovaColors.Ink)
    }

    @Test
    fun lightPackSurfacesAreLightAndReadable() {
        for (pack in AppSettings.THEME_PACKS) {
            NovaColors.applyPack(pack)
            // Light surfaces really are light in every pack...
            assertTrue(
                contrastRatio(Color(0xFF12121F), NovaColors.lightSurface) >= 4.5f
            )
            assertTrue(
                contrastRatio(Color(0xFF12121F), NovaColors.lightBackground) >= 4.5f
            )
            assertTrue(
                contrastRatio(Color(0xFF3D3D55), NovaColors.lightSurfaceVariant) >= 4.5f
            )
            // ...and dark text tokens stay readable on dark ink.
            assertTrue(contrastRatio(NovaColors.TextSecondary, NovaColors.Ink) >= 4.5f)
            assertTrue(contrastRatio(NovaColors.TextTertiary, NovaColors.Ink) >= 4.5f)
        }
        // Light surfaces differ per pack (subtle tint exists).
        val surfaces = AppSettings.THEME_PACKS.map { pack ->
            NovaColors.applyPack(pack)
            NovaColors.lightSurfaceVariant
        }
        assertTrue(surfaces.distinct().size > 1)
    }

    @Test
    fun readableOnPicksContrastSafeForeground() {
        // White on amber/teal/indigo accents was 1.9-3.0:1.
        for (accent in AppSettings.ACCENTS) {
            val bg = accentColor(accent)
            assertTrue(
                "$accent onPrimary contrast",
                contrastRatio(readableOn(bg), bg) >= 4.5f,
            )
            for (trioColor in NovaColors.accentTrio(accent)) {
                assertTrue(contrastRatio(readableOn(trioColor), trioColor) >= 4.5f)
            }
        }
        assertEquals(Color.Black, readableOn(Color(0xFFF59E0B)))
        assertEquals(Color.White, readableOn(Color(0xFF12121F)))
        // Badge contrast fixes.
        assertTrue(contrastRatio(Color.White, NovaColors.LiveRed) >= 4.5f)
        assertNotEquals(Color(0xFFEF4444), NovaColors.LiveRed)
    }

    @Test
    fun nebulaDefaultUnchanged() {
        val defaults = AppSettings()
        assertEquals("Nebula Silk", defaults.designTheme)
        assertEquals("Nova", defaults.themePack)
        assertEquals(false, defaults.amoledBlack)
    }
}

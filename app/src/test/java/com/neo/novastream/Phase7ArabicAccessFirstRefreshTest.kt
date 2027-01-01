package com.neo.novastream

import com.neo.novastream.data.CatalogProgress
import com.neo.novastream.ui.L10n
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 7: Arabic / accessibility / first refresh.
 * Behaviour: every audited string translates in Arabic
 * mode (exact or template), first-ever refresh progress
 * is indeterminate instead of invented, normal refresh
 * stays denominator-backed. Wiring claims read source
 * bytes for the touch target and indeterminate UI.
 */
class Phase7ArabicAccessFirstRefreshTest {

    private fun root(): File {
        val marker =
            "app/src/main/java/com/neo/novastream/ui/" +
                "CatalogLoadingScreen.kt"
        return listOf(File("."), File(".."), File("../.."))
            .firstOrNull { File(it, marker).exists() }
            ?: error("repo root not found")
    }

    private fun src(path: String): String =
        File(root(), path).readText()

    @Test
    fun auditedStringsTranslateInArabic() {
        val wasArabic = L10n.arabic
        try {
            L10n.arabic = true
            val exact = listOf(
                "Audio follows focus", "All live", "Now",
                "Tomorrow", "Once", "Prev ep", "Next ep",
                "On now", "Loading guide…", "No guide data",
                "No guide data for this channel.",
                "Show more channels", "Reminder set",
                "Record", "Seek on TV", "● LIVE",
                "Live edge", "Read more",
                "Tap to start over", "Tap to watch catch-up",
                "All categories", "No channels available",
                "No favorite channels yet — tap the " +
                    "heart on a channel",
                "Channels you watch will appear here",
                "No channels match", "No programme guide",
                "Downloading catalog…",
                "No live channels are available for " +
                    "multi-view on this profile.",
                "Your account/device allows one live " +
                    "connection, so multi-view stays on " +
                    "one channel.",
                "Channels you watch will appear here " +
                    "with their programme guide.",
                "No live channels are available " +
                    "on this profile.",
                "Favorite some live channels and their " +
                    "programme guide will appear here.",
            )
            for (text in exact) {
                assertTrue(
                    "missing Arabic: $text",
                    L10n.hasTranslation(text),
                )
                assertTrue(
                    "still English: $text",
                    L10n.t(text) != text,
                )
            }
            // Interpolated guide / refresh lines.
            val templated = listOf(
                "Now: News at Nine",
                "Next: Late Film",
                "On now: News at Nine · 21:00 – 22:00",
                "Catch-up · last 3 days",
                "Catch-up · last 1 day",
                "Downloading catalog… 42%",
                "1 channel", "2 channels", "4 channels",
            )
            for (text in templated) {
                assertTrue(
                    "missing template: $text",
                    L10n.hasTranslation(text),
                )
                assertTrue(
                    "still English: $text",
                    L10n.t(text).any { it in '؀'..'ۿ' },
                )
            }
            // Named examples carry the intended Arabic.
            assertEquals("الآن", L10n.t("Now"))
            assertEquals("غدًا", L10n.t("Tomorrow"))
            assertEquals("مرة واحدة", L10n.t("Once"))
            assertEquals("الحلقة السابقة", L10n.t("Prev ep"))
            assertEquals("الحلقة التالية", L10n.t("Next ep"))
            // English mode untouched.
            L10n.arabic = false
            assertEquals("Now", L10n.t("Now"))
            assertEquals(
                "Audio follows focus",
                L10n.t("Audio follows focus"),
            )
        } finally {
            L10n.arabic = wasArabic
        }
    }

    @Test
    fun firstRefreshIndeterminateNormalRefreshKnown() {
        // First-ever: no previous signals.
        val first = CatalogProgress.BytePlan(emptyMap())
        assertFalse(first.hasPrevious)
        assertFalse(first.overallKnown())
        assertFalse(first.sectionKnown("vod"))
        first.complete("vodCats", 10_000)
        first.updateItems("vod", 20_000)
        first.update("vod", 5_000_000, -1)
        assertFalse(first.sectionKnown("vod"))
        assertFalse(first.overallKnown())
        assertEquals(0, first.percent())
        // Normal refresh: previous counts back every
        // percent from the start, unchanged.
        val normal = CatalogProgress.BytePlan(
            CatalogProgress.Previous(
                itemCounts = mapOf(
                    "live" to 11_026L, "vod" to 32_878L,
                    "series" to 16_074L,
                ),
            ),
        )
        assertTrue(normal.hasPrevious)
        assertTrue(normal.overallKnown())
        assertTrue(normal.sectionKnown("vod"))
        normal.updateItems("vod", 16_439)
        assertTrue(normal.sectionPercent("vod") in 40..60)
    }

    @Test
    fun wiringTouchTargetAndIndeterminateUi() {
        val episodes = src(
            "app/src/main/java/com/neo/novastream/ui/" +
                "DetailEpisodesProfiles.kt",
        )
        // Episode download button: 48dp minimum
        // interactive size, no 36dp touch target left.
        assertTrue(
            episodes.contains(
                "minimumInteractiveComponentSize()",
            ),
        )
        assertFalse(
            episodes.contains("Modifier.size(36.dp)"),
        )
        // Bypass sites now route through L10n.
        assertTrue(
            episodes.contains("append(L10n.t(\"Read more\"))"),
        )
        val sheets = src(
            "feature/player/src/main/java/com/neo/" +
                "novastream/player/PlayerSheets.kt",
        )
        assertTrue(
            sheets.contains("L10n.t(\"Seek on TV\")"),
        )
        assertTrue(sheets.contains("L10n.t(\"● LIVE\")"))
        val loading = src(
            "app/src/main/java/com/neo/novastream/ui/" +
                "CatalogLoadingScreen.kt",
        )
        // Unknown percent renders indeterminate text/bar,
        // known percent keeps the exact design/number.
        assertTrue(loading.contains("overallKnown"))
        assertTrue(
            loading.contains("L10n.t(\"Downloading catalog…\")"),
        )
        assertTrue(loading.contains("loadIndeterminate"))
        val vm = src(
            "app/src/main/java/com/neo/novastream/ui/" +
                "AppViewModel.kt",
        )
        assertTrue(vm.contains("fun overallShown()"))
        assertTrue(vm.contains("bytePlan.sectionKnown("))
        // The invented asymptote is gone for good.
        val progress = src(
            "data/src/main/java/com/neo/novastream/" +
                "data/CatalogProgress.kt",
        )
        assertFalse(progress.contains("FIRST_LOAD_ITEM_SCALE"))
        assertFalse(progress.contains("firstLoadFraction"))
    }
}

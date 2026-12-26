package com.neo.novastream

import com.neo.novastream.ui.L10n
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Arabic RTL audit patch 1 (A+B): letter-spacing guard + localized leftovers. */
class ArabicRtlBatchATest {
    private fun root(): File {
        val marker = "app/src/main/java/com/neo/novastream/ui/HomeAccountPanel.kt"
        return listOf(File("."), File(".."), File("../.."))
            .firstOrNull { File(it, marker).exists() }
            ?: error("repo root not found")
    }

    @Test fun arabicLabelsHaveNoLetterSpacing() {
        val root = root()
        val panel = File(
            root,
            "app/src/main/java/com/neo/novastream/ui/HomeAccountPanel.kt",
        ).readText()
        val detail = File(
            root,
            "app/src/main/java/com/neo/novastream/ui/ItemDetailScreen.kt",
        ).readText()
        assertTrue(panel.contains("if (L10n.arabic) 0.sp else 0.8.sp"))
        assertTrue(detail.contains("if (L10n.arabic) 0.sp else 0.8.sp"))
        assertFalse(panel.contains("letterSpacing = 0.8.sp"))
    }

    @Test fun localizedLeftoversHaveTranslations() {
        val phrases = listOf(
            "Live TV", "Waiting", "Waiting…", "Loading… 42%",
            "File missing", "File missing — delete to remove",
            "Downloaded", "Downloaded — tap to play offline",
            "Download", "Downloading 42%", "Downloading… 42%",
            "Downloading…", "Paused", "Failed",
            "Failed — tap Retry to resume", "Unknown status",
            "4-digit PIN", "Movie",
        )
        for (phrase in phrases) {
            assertTrue(phrase, L10n.hasTranslation(phrase))
        }
        val wasArabic = L10n.arabic
        try {
            L10n.arabic = true
            assertTrue(L10n.channels(5).contains("٥"))
            assertTrue(L10n.t("Loading… 42%").contains("٤٢"))
        } finally {
            L10n.arabic = wasArabic
        }
    }
}

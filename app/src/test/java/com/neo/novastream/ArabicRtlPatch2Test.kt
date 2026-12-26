package com.neo.novastream

import com.neo.novastream.ui.L10n
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Arabic RTL audit patch 2: bidi isolation, digits, RTL progress, dates. */
class ArabicRtlPatch2Test {
    @Test fun isolateWrapsEmbeddedTitlesInArabicOnly() {
        val wasArabic = L10n.arabic
        try {
            L10n.arabic = true
            assertEquals("⁦Movie 2⁩", L10n.isolate("Movie 2"))
            assertTrue(L10n.t("Delete Movie 2?").contains("⁦Movie 2⁩؟"))
            assertTrue(L10n.t("Play Title!").contains("⁦Title!⁩"))
            assertTrue(L10n.number(1234).contains("١"))
            assertTrue(L10n.date(1766707200000L).any { it in '؀'..'ۿ' })
            L10n.arabic = false
            assertEquals("Movie 2", L10n.isolate("Movie 2"))
        } finally {
            L10n.arabic = wasArabic
        }
    }

    @Test fun progressOriginAndDatesAreRtlAware() {
        val marker = "app/src/main/java/com/neo/novastream/ui/CatalogLoadingScreen.kt"
        val root = listOf(File("."), File(".."), File("../.."))
            .firstOrNull { File(it, marker).exists() }
            ?: error("repo root not found")
        val catalog = File(root, marker).readText()
        val downloads = File(
            root,
            "app/src/main/java/com/neo/novastream/ui/DownloadsScreen.kt",
        ).readText()
        assertTrue(catalog.contains("if (L10n.arabic) 1f else 0f"))
        assertTrue(downloads.contains("L10n.date(entry.createdAt)"))
        assertTrue(!downloads.contains("SimpleDateFormat"))
    }
}

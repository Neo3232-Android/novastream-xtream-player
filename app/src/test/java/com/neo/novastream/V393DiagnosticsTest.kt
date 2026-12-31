package com.neo.novastream

import com.neo.novastream.data.AdultFilter
import com.neo.novastream.data.ArtPrefetch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.2.393: Mohammed diagnostics home_derived 2555ms,
 * steady jank issue/gpu dominant, art tiers ~2.5s, See All
 * scroll stutter (grid never reported scrolling). */
class V393DiagnosticsTest {
    private fun src(path: String): String {
        val roots = listOf(File("."), File("app"), File(".."))
        for (r in roots) {
            val f = File(r, path)
            if (f.exists()) return f.readText()
        }
        error("missing $path")
    }

    @Test fun artTierBudgetBounded() {
        assertTrue(ArtPrefetch.TIER_BUDGET_MS <= 1_200L)
        assertTrue(ArtPrefetch.HOME_CAP <= 8)
        assertTrue(ArtPrefetch.BROWSE_AHEAD <= 16)
        assertFalse(
            ArtPrefetch.tierShouldContinue(
                ArtPrefetch.TIER_BUDGET_MS, 5,
            ),
        )
    }

    @Test fun adultFilterSemanticsUnchanged() {
        assertFalse(AdultFilter.isAdult("Sex Education"))
        assertFalse(AdultFilter.isAdult("Essex County"))
        assertTrue(AdultFilter.isAdult("Adult Movies 18+"))
        assertTrue(AdultFilter.isAdult("Sex"))
        assertFalse(AdultFilter.isAdult("The Lord of the Rings"))
    }

    @Test fun seeAllReportsScrollingOpaqueBackdrop() {
        val home = src(
            "src/main/java/com/neo/novastream/ui/HomeScreen.kt",
        )
        assertTrue(home.contains("ScrollGate.setSource(\"seeall\""))
        val seeAll = home.substringAfter("seeAll?.let")
        // v1.2.395: removing the backdrop made See All
        // transparent over Home. Opaque window-aligned
        // backdrop is required; screenshot golden proves
        // Home does not show through.
        assertTrue(
            seeAll.substringBefore("if (showCustomizeHome)")
                .contains("WindowAlignedAmbientBackdrop("),
        )
    }

    @Test fun homeDerivedExactSnapshotShortCircuit() {
        val vm = src(
            "src/main/java/com/neo/novastream/ui/AppViewModel.kt",
        )
        assertTrue(vm.contains("snapExact"))
        assertEquals(
            true,
            vm.contains("it.catalogFetchedAt =="),
        )
    }
}

package com.neo.novastream

import com.neo.novastream.ui.CatalogLoadState
import com.neo.novastream.ui.UiState
import com.neo.novastream.ui.UpdateState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StructuralPhase3Test {
    @Test fun hotFieldsStayOutOfUiState() {
        val fields = UiState::class.java.declaredFields.map { it.name }.toSet()
        val hot = setOf(
            "loadStep", "loadedLiveCount", "loadedVodCount",
            "loadedSeriesCount", "loadLivePercent", "loadVodPercent",
            "loadSeriesPercent", "availableUpdates", "showUpdateDialog",
            "updateChecking", "updateProgress", "updateStatus",
        )
        assertTrue(fields.intersect(hot).isEmpty())
        // Rarely-changing branch flags stay in UiState by design.
        assertTrue("showLoadingScreen" in fields)
        assertTrue("catalogUpdating" in fields)
    }

    @Test fun sliceDefaultsMatchOldUiStateDefaults() {
        val load = CatalogLoadState()
        assertEquals("", load.loadStep)
        assertEquals(-1, load.loadedLiveCount)
        // -1 = unknown total, indeterminate (Phase 7).
        assertEquals(-1, load.loadSeriesPercent)
        val update = UpdateState()
        assertFalse(update.updateAvailable)
        assertEquals(-1, update.updateProgress)
        assertEquals("", update.updateStatus)
    }
}

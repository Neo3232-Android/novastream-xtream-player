package com.neo.novastream

import com.neo.novastream.ui.DownloadsState
import com.neo.novastream.ui.MetadataState
import com.neo.novastream.ui.ProgressState
import com.neo.novastream.ui.UiState
import org.junit.Assert.assertTrue
import org.junit.Test

class StructuralUiStateSplitTest {

    @Test fun hotMetadataAndDownloadsStayOutOfUiState() {
        val fields = UiState::class.java.declaredFields.map { it.name }.toSet()
        val hot = setOf(
            "downloads", "personPhotos", "tmdbCast",
            "filmographyCache", "externalActorTitles",
            "filmographyLoading", "trailerCache",
            "history", "continueWatching", "castIndex",
            "peopleIndex",
        )
        assertTrue(fields.intersect(hot).isEmpty())
        // Rarely-changing root fields stay in UiState by design.
        assertTrue("catalog" in fields)
        assertTrue("settings" in fields)
        assertTrue("showLoadingScreen" in fields)
    }

    @Test fun sliceDefaultsMatchOldUiStateDefaults() {
        val metadata = MetadataState()
        assertTrue(metadata.personPhotos.isEmpty())
        assertTrue(metadata.tmdbCast.isEmpty())
        assertTrue(metadata.externalActorTitles.isEmpty())
        assertTrue(metadata.filmographyLoading.isEmpty())
        assertTrue(metadata.castIndex.isEmpty())
        assertTrue(DownloadsState().downloads.isEmpty())
        assertTrue(ProgressState().history.isEmpty())
        assertTrue(ProgressState().continueWatching.isEmpty())
    }
}

package com.neo.novastream

import com.neo.novastream.data.ArtSlot
import com.neo.novastream.data.UiArtDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Perf120PosterTest {
    @Test fun samePictureSharesKeyAcrossVersions() {
        val provider = UiArtDecision(
            identityKey = "cid|VOD|x", slot = ArtSlot.POSTER_GRID,
            url = "https://image.tmdb.org/t/p/w342/a.jpg", version = 0,
        )
        val record = provider.copy(
            url = "https://image.tmdb.org/t/p/w500/a.jpg", version = 1,
        )
        assertEquals(provider.cacheKey, record.cacheKey)
        assertEquals(provider.pictureKey, record.pictureKey)
        val changed = provider.copy(
            url = "https://image.tmdb.org/t/p/w342/b.jpg",
        )
        assertNotEquals(provider.cacheKey, changed.cacheKey)
    }

    @Test fun featuredPlaceholderIsBackdropKind() {
        assertEquals(
            "backdrop-thumb", ArtSlot.BACKDROP_FEATURED.placeholderKey,
        )
    }

    @Test fun refreshVoteAndHerdGuards() {
        fun src(path: String) = listOf(
            File(path), File("../$path"), File("app/$path"),
        ).first { it.exists() }.readText()
        val refresh = src(
            "ui/src/main/java/com/neo/novastream/ui/RefreshRate.kt",
        )
        assertTrue(refresh.contains("REQUESTED_FRAME_RATE_CATEGORY_HIGH"))
        assertTrue(refresh.contains("isFrameRatePowerSavingsBalanced"))
        assertTrue(refresh.contains("preferredDisplayModeId != best.modeId"))
        val art = src(
            "data/src/main/java/com/neo/novastream/data/ArtRecord.kt",
        )
        assertTrue(art.contains("requestResolve = false"))
        val main = src(
            "app/src/main/java/com/neo/novastream/MainActivity.kt",
        )
        assertTrue(
            main.indexOf("RefreshRate.apply") <
                main.indexOf("setContent {"),
        )
    }
}

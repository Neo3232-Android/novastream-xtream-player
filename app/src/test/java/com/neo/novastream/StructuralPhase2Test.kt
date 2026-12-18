package com.neo.novastream

import com.neo.novastream.data.Store
import com.neo.novastream.data.trimStringCacheBytes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StructuralPhase2Test {
    @Test fun cacheStoreContainsOnlyDisposableKeys() {
        assertEquals(
            setOf(
                "cast_index", "person_photos_v4", "filmography_v1",
                "trailer_cache_v1", "channel_logos_v1",
                "imdb_ratings_v2", "tmdb_ratings_v3",
                "skip_segments_v1", "tmdb_cast_v3", "backdrop_art_v1",
                "series_detail_cache_v1", "franchise_members_v1",
            ),
            Store.CACHE_KEY_NAMES,
        )
        val userKeys = setOf(
            "profiles", "settings", "favorites", "history",
            "continue_watching", "downloads", "taste_signals_v1",
            "viewer_profiles_v1", "active_viewers_v1",
        )
        assertTrue(Store.CACHE_KEY_NAMES.intersect(userKeys).isEmpty())
    }

    @Test fun byteTrimDropsMissesThenEldest() {
        val entries = linkedMapOf(
            "miss" to "!123",
            "old" to "x".repeat(100),
            "new" to "y".repeat(100),
        )
        val trimmed = trimStringCacheBytes(entries, 10, 140)
        assertEquals(setOf("new"), trimmed.keys)
    }

    @Test fun byteTrimDropsSingleOversizedValue() {
        val trimmed = trimStringCacheBytes(
            mapOf("big" to "x".repeat(10_000)), 10, 1_000,
        )
        assertTrue(trimmed.isEmpty())
    }

    @Test fun countTrimStillApplies() {
        val entries = (1..10).associate { "k$it" to "v$it" }
        assertEquals(3, trimStringCacheBytes(entries, 3, 1_000_000).size)
    }
}

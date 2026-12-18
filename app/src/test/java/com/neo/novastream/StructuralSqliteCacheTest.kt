package com.neo.novastream

import com.neo.novastream.data.CacheDbLogic
import com.neo.novastream.data.Store
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StructuralSqliteCacheTest {

    @Test fun sqliteCachesAreDisposableSubsetOnly() {
        assertTrue(
            Store.CACHE_KEY_NAMES.containsAll(Store.SQLITE_CACHE_NAMES),
        )
        val userKeys = setOf(
            "profiles", "settings", "favorites", "history",
            "continue_watching", "downloads", "taste_signals_v1",
            "viewer_profiles_v1", "active_viewers_v1",
            "home_snapshot_v1", "new_episodes_v1",
        )
        assertTrue(Store.SQLITE_CACHE_NAMES.intersect(userKeys).isEmpty())
        // Typed/list caches stay in the cache DataStore by design.
        assertTrue("cast_index" !in Store.SQLITE_CACHE_NAMES)
        assertTrue("filmography_v1" !in Store.SQLITE_CACHE_NAMES)
    }

    @Test fun diffWritesOnlyNewAndChangedRows() {
        val old = listOf(
            CacheDbLogic.Row("a", "1", 0),
            CacheDbLogic.Row("b", "2", 1),
            CacheDbLogic.Row("c", "3", 2),
        )
        val plan = CacheDbLogic.planReplace(
            old,
            linkedMapOf("a" to "1", "b" to "changed", "d" to "4"),
        )
        assertEquals(listOf("c"), plan.deletes)
        assertEquals(2, plan.upserts.size)
        val changed = plan.upserts.first { it.key == "b" }
        assertEquals(1L, changed.seq) // keeps first-seen position
        val added = plan.upserts.first { it.key == "d" }
        assertEquals(3L, added.seq) // appends above old maximum
    }

    @Test fun unchangedSaveWritesNothing() {
        val old = (0 until 100).map {
            CacheDbLogic.Row("k$it", "v$it", it.toLong())
        }
        val same = old.associate { it.key to it.value }
        val plan = CacheDbLogic.planReplace(old, same)
        assertTrue(plan.upserts.isEmpty())
        assertTrue(plan.deletes.isEmpty())
    }

    @Test fun evictionDropDoesNotRewriteSurvivors() {
        // Trim drops eldest, appends fresh: survivors keep seq,
        // so only the fresh rows are written.
        val old = (0 until 10).map {
            CacheDbLogic.Row("k$it", "v$it", it.toLong())
        }
        val next = LinkedHashMap<String, String>()
        (5 until 10).forEach { next["k$it"] = "v$it" }
        next["fresh"] = "x"
        val plan = CacheDbLogic.planReplace(old, next)
        assertEquals(
            listOf("k0", "k1", "k2", "k3", "k4"), plan.deletes,
        )
        assertEquals(listOf("fresh"), plan.upserts.map { it.key })
        assertEquals(10L, plan.upserts.single().seq)
    }

    @Test fun emptyOldImportsEverythingInOrder() {
        val plan = CacheDbLogic.planReplace(
            emptyList(),
            linkedMapOf("x" to "1", "y" to "2"),
        )
        assertEquals(listOf(0L, 1L), plan.upserts.map { it.seq })
        assertTrue(plan.deletes.isEmpty())
    }
}

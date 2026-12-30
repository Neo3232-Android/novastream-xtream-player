package com.neo.novastream

import androidx.compose.runtime.snapshots.Snapshot
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.Diagnostics
import com.neo.novastream.data.ShardedSnapshotMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.2.385 GT 6 crash + jank diagnostics (Mohammed
 * 2026-12-30): HeroCarousel mergedGenre read
 * ImdbRatings.resolved inside a pager subcomposition and
 * threw "Reading a state that was created after the
 * snapshot was taken". Sharded reads/writes must survive a
 * snapshot that predates the map, titleKey's ASCII fast
 * path must keep exact keys, and frame diagnostics must
 * separate startup from steady scrolling by phase.
 */
class V386CrashJankTest {

    @Test
    fun `read in snapshot taken before map creation does not crash`() {
        val stale = Snapshot.takeSnapshot()
        try {
            // Map (and its 512 shard state records) created
            // AFTER the snapshot was taken: the exact crash
            // ordering. A raw SnapshotStateMap.get throws
            // IllegalStateException here.
            val map = ShardedSnapshotMap<String>(shardCount = 8)
            map["a"] = "1"
            val read = stale.enter { map["a"] }
            assertEquals("1", read)
            val contains = stale.enter { map.containsKey("a") }
            assertTrue(contains)
            val size = stale.enter { map.size }
            assertEquals(1, size)
            val empty = stale.enter { map.isEmpty() }
            assertFalse(empty)
            val snapshot = stale.enter { map.snapshotMap() }
            assertEquals(mapOf("a" to "1"), snapshot)
            val entries = stale.enter { map.entries.size }
            assertEquals(1, entries)
        } finally {
            stale.dispose()
        }
    }

    @Test
    fun `write in snapshot taken before map creation does not crash`() {
        val stale = Snapshot.takeSnapshot()
        try {
            val map = ShardedSnapshotMap<String>(shardCount = 8)
            stale.enter { map["b"] = "2" }
            assertEquals("2", map["b"])
            stale.enter { map.remove("b") }
            assertEquals(null, map["b"])
            stale.enter {
                map.putAllBatched(mapOf("c" to "3", "d" to "4"))
            }
            assertEquals("3", map["c"])
            assertEquals("4", map["d"])
            stale.enter { map.removeAllBatched(listOf("c")) }
            assertEquals(null, map["c"])
            stale.enter { map.clear() }
            assertTrue(map.isEmpty())
        } finally {
            stale.dispose()
        }
    }

    @Test
    fun `title key ascii fast path exact keys`() {
        assertEquals("dark knight", CatalogQuery.titleKey("The Dark Knight"))
        assertEquals("avengers", CatalogQuery.titleKey("The Avengers 2012 4K"))
        assertEquals("1917", CatalogQuery.titleKey("1917"))
        assertEquals(
            "2001 space odyssey",
            CatalogQuery.titleKey("2001: A Space Odyssey"),
        )
        assertEquals("heat", CatalogQuery.titleKey("EN - Heat 720"))
        assertEquals("heat", CatalogQuery.titleKey("Heat 2160p"))
        // abd-token folding exactly as personKey applies it:
        // leading "abd aziz" has no leading space, no fold;
        // mid-title folds.
        assertEquals(
            "abd aziz story",
            CatalogQuery.titleKey("Abd Aziz Story"),
        )
        assertEquals(
            "story abdel aziz",
            CatalogQuery.titleKey("Story Abd Aziz"),
        )
        assertEquals(
            "story abdullah",
            CatalogQuery.titleKey("Story Abd Allah"),
        )
        assertEquals(
            "story abdel aziz",
            CatalogQuery.titleKey("Story Abdelaziz"),
        )
        // All-quality title falls back to personKey(raw).
        assertEquals("4k hd", CatalogQuery.titleKey("4K HD"))
        assertEquals("", CatalogQuery.titleKey("   "))
        // Slow paths unchanged: possessive, brackets, Arabic.
        assertEquals(
            "marvel avengers",
            CatalogQuery.titleKey("Marvel's The Avengers"),
        )
        assertEquals(
            "ghosted",
            CatalogQuery.titleKey("Ghosted [4K] (2023)"),
        )
        assertEquals(
            CatalogQuery.titleKey("أحمد"),
            CatalogQuery.titleKey("احمد"),
        )
    }

    @Test
    fun `frame phase line separates startup and dominant phase`() {
        Diagnostics.clearForTest()
        Diagnostics.setEnabled(true)
        try {
            Diagnostics.recordFrame(
                40L, startup = true,
                phasesMs = mapOf("draw" to 30L, "gpu" to 5L),
            )
            Diagnostics.recordFrame(
                30L, startup = false,
                phasesMs = mapOf("draw" to 4L, "gpu" to 20L),
            )
            Diagnostics.recordFrame(
                28L, startup = false,
                phasesMs = mapOf("draw" to 18L, "gpu" to 3L),
            )
            Diagnostics.recordFrame(
                8L, startup = false,
                phasesMs = mapOf("draw" to 6L),
            )
            val line = Diagnostics.framePhaseLine()
            assertTrue(line, line.contains("framesSteady=3 janky=2"))
            assertTrue(line, line.contains("framesStartup=1 janky=1"))
            assertTrue(line, line.contains("gpu=1"))
            assertTrue(line, line.contains("draw=1"))
        } finally {
            Diagnostics.clearForTest()
        }
    }
}

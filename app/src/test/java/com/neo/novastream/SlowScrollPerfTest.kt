package com.neo.novastream

import com.neo.novastream.data.ArtSlot
import com.neo.novastream.data.ShardedSnapshotMap
import com.neo.novastream.data.UiArtDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SlowScrollPerfTest {
    @Test fun pictureKeySameAcrossTmdbSizesAndStable() {
        val a = UiArtDecision(
            "id", ArtSlot.POSTER_GRID,
            url = "https://image.tmdb.org/t/p/w342/abc.jpg",
        )
        val b = UiArtDecision(
            "id", ArtSlot.POSTER_DETAIL,
            url = "https://image.tmdb.org/t/p/w500/abc.jpg",
        )
        assertEquals(a.pictureKey, b.pictureKey)
        assertEquals(a.pictureKey, a.pictureKey)
        assertEquals(16, a.pictureKey.length)
    }

    @Test fun shardedMapBehavesLikeMap() {
        val m = ShardedSnapshotMap<String>()
        repeat(500) { m["k$it"] = "v$it" }
        assertEquals(500, m.size)
        assertEquals("v42", m["k42"])
        assertTrue("k7" in m)
        m.remove("k7")
        assertEquals(499, m.toMap().size)
        m.putAll(mapOf("x" to "y"))
        assertEquals("y", m["x"])
    }

    /**
     * v1.2.375 crash regression: bulk cache load applied a
     * mutable snapshot on a background thread while another
     * writer touched the same shards, and
     * SnapshotApplyConflictException killed the app.
     * putAllBatched/removeAllBatched must absorb conflicts
     * (retry, then direct writes) and never throw, with every
     * entry landing despite a hammering concurrent writer.
     */
    @Test fun batchedBulkWriteSurvivesConcurrentWriter() {
        val m = ShardedSnapshotMap<String>()
        val stop = java.util.concurrent.atomic.AtomicBoolean(false)
        val writer = Thread {
            var i = 0
            while (!stop.get()) {
                m["hot${i % 64}"] = "w$i"
                i++
            }
        }
        writer.start()
        try {
            repeat(5) { round ->
                val bulk = (0 until 4_000).associate {
                    "bulk$round-$it" to "v$it"
                }
                m.putAllBatched(bulk)
                assertEquals("v3999", m["bulk$round-3999"])
                m.removeAllBatched(bulk.keys.take(1_000))
                assertEquals(null, m["bulk$round-0"])
                assertEquals("v3999", m["bulk$round-3999"])
            }
        } finally {
            stop.set(true)
            writer.join(5_000)
        }
    }
}

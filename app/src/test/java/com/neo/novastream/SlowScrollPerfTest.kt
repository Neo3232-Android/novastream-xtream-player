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
}

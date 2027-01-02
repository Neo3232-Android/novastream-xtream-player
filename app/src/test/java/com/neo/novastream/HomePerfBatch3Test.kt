package com.neo.novastream

import com.neo.novastream.data.ArtRecords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Home-perf batch 3: batched art-snapshot publish, no freeze
 * effect for landed art, allocation-free canonical id.
 */
class HomePerfBatch3Test {

    private fun read(path: String): String =
        listOf(File(path), File("../$path"))
            .first { it.exists() }.readText()

    @Test
    fun normalizedCanonicalIdMatchesTrimLowercase() {
        assertEquals(
            "tmdb:movie:123",
            ArtRecords.normalizedCanonicalId("tmdb:movie:123"),
        )
        assertEquals(
            "tmdb:movie:123",
            ArtRecords.normalizedCanonicalId("  TMDB:Movie:123 "),
        )
        assertEquals("", ArtRecords.normalizedCanonicalId(""))
        assertEquals(
            "tt0133093",
            ArtRecords.normalizedCanonicalId("tt0133093"),
        )
    }

    @Test
    fun normalizedCanonicalIdReusesCleanString() {
        val clean = "tmdb:series:456"
        assertSame(
            clean,
            ArtRecords.normalizedCanonicalId(clean),
        )
    }

    @Test
    fun snapshotPublishIsBatched() {
        val source = read(
            "data/src/main/java/com/neo/novastream/data/" +
                "ArtRecord.kt",
        )
        // Conflict-safe batched publish (v1.2.376): raw
        // withMutableSnapshot bulk applies crashed on
        // concurrent writers; the batched helper retries.
        assertTrue(source.contains("putAllBatched"))
    }

    @Test
    fun landedArtSkipsFreezeEffect() {
        val source = read(
            "ui/src/main/java/com/neo/novastream/ui/" +
                "ComponentsPoster.kt",
        )
        assertTrue(source.contains("if (frozen.pending && !fallbackAccepted)"))
    }
}

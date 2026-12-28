package com.neo.novastream

import com.neo.novastream.data.IdentityMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Whole-app stutter batch 1: one global metadata budget. */
class PerfStutterBatch1Test {
    private fun read(path: String): String =
        listOf(File(path), File("../$path"))
            .first { it.exists() }.readText()

    @Test
    fun metadataBudgetIsBounded() {
        assertEquals(3, IdentityMetadata.TOTAL_BUDGET)
        assertEquals(1, IdentityMetadata.BACKGROUND_BUDGET)
        val source = read(
            "data/src/main/java/com/neo/novastream/data/" +
                "IdentityMetadata.kt",
        )
        assertTrue(source.contains("BackgroundWorkGate.awaitIdleStrict()"))
        assertTrue(source.contains("priority = true"))
    }

    @Test
    fun artChunkIsSmall() {
        val source = read(
            "data/src/main/java/com/neo/novastream/data/" +
                "ArtRecord.kt",
        )
        assertTrue(source.contains("pending.chunked(16)"))
    }

    @Test
    fun visibleArtResolveSkipsSettleGate() {
        // A visible placeholder must not wait out the 2.5s
        // background settle gate (detail poster seconds).
        val source = read(
            "data/src/main/java/com/neo/novastream/data/" +
                "ArtRecord.kt",
        )
        assertTrue(
            source.contains(
                "BackgroundWorkGate.awaitNotScrolling()",
            ),
        )
        assertTrue(source.contains("urgent: Boolean = false"))
    }
}

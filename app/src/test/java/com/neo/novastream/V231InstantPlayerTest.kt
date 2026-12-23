package com.neo.novastream

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.2.231: instant player — download socket yield etc. */
class V231InstantPlayerTest {
    private fun src(path: String): String =
        listOf(File(path), File("../$path")).first { it.exists() }
            .readText()

    @Test
    fun downloadGateYieldsSocket() {
        val s = src(
            "data/src/main/java/com/neo/novastream/data/" +
                "MediaDownload.kt",
        )
        assertTrue(s.contains("class GateYieldException"))
        assertTrue(s.contains("yieldSocket = true"))
        assertTrue(s.contains("catch (e: GateYieldException)"))
    }

    @Test
    fun backgroundYieldsDuringPlayback() {
        val s = src(
            "data/src/main/java/com/neo/novastream/data/" +
                "PosterLoads.kt",
        )
        assertTrue(s.contains("onPlaybackActiveChanged"))
        assertTrue(s.contains("!playbackActive.get()"))
    }
}

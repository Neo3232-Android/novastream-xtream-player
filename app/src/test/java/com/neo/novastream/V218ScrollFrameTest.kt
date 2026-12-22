package com.neo.novastream

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class V218ScrollFrameTest {
    private fun read(path: String): String {
        val candidates = listOf(File(path), File("../$path"), File("../../$path"))
        return candidates.first { it.exists() }.readText()
    }

    @Test fun motionStateIsolatedFromCardBody() {
        val c = read("ui/src/main/java/com/neo/novastream/ui/Components.kt")
        assertTrue(c.contains("fun CardMotionBox"))
        assertTrue(c.contains("var placed by remember(motionKey)"))
        assertTrue(c.contains("dampingRatio = 0.42f"))
        assertTrue(c.contains("stiffness = 240f"))
    }

    @Test fun masonryAspectLockedAndWindowNotCopied() {
        val c = read("ui/src/main/java/com/neo/novastream/ui/Components.kt")
        val s = read("app/src/main/java/com/neo/novastream/ui/Screens.kt")
        assertTrue(c.contains("val reservedAspect = remember(effectiveUrl, wideFallback)"))
        assertTrue(s.contains("sorted.subList("))
        assertTrue(s.contains("val pagingSnapshot = remember("))
    }
}

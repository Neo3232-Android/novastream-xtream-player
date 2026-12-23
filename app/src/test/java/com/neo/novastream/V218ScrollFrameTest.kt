package com.neo.novastream

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class V218ScrollFrameTest {
    // Components.kt / Screens.kt split (audit J): for those
    // guards read the whole split package; other files as-is.
    private fun read(path: String): String {
        val file = listOf(File(path), File("../$path"), File("../../$path"))
            .first { it.exists() }
        if (!path.endsWith("Components.kt") &&
            !path.endsWith("Screens.kt")
        ) {
            return file.readText()
        }
        return file.parentFile
            .listFiles { f -> f.extension == "kt" }
            .orEmpty().sortedBy { it.name }
            .joinToString("\n") { it.readText() }
    }

    @Test fun motionStateIsolatedFromCardBody() {
        val c = read("ui/src/main/java/com/neo/novastream/ui/Components.kt")
        assertTrue(c.contains("fun CardMotionBox"))
        assertTrue(c.contains("LaunchedEffect(motionKey, entranceGate)"))
        assertTrue(c.contains("dampingRatio = 0.42f"))
        assertTrue(c.contains("stiffness = 240f"))
    }

    @Test fun masonryAspectLockedAndWindowNotCopied() {
        val c = read("ui/src/main/java/com/neo/novastream/ui/Components.kt")
        val s = read("app/src/main/java/com/neo/novastream/ui/Screens.kt")
        assertTrue(c.contains("val reservedAspect = remember(effectiveUrl, wideFallback)"))
        assertTrue(s.contains("sorted.subList("))
        assertTrue(s.contains("Room Paging over the"))
    }
}

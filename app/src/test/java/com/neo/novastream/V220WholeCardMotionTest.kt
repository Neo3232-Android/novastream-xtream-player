package com.neo.novastream

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class V220WholeCardMotionTest {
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

    @Test fun cardMotionLayerComesBeforeCardChrome() {
        val s = read(
            "ui/src/main/java/com/neo/novastream/ui/Components.kt",
        )
        val box = s.substringAfter("fun CardMotionBox")
            .substringBefore("fun ClippedExpand")
        // Whole card moves: graphicsLayer first, then the
        // caller's clip/background/border modifier.
        assertTrue(box.contains("Modifier\n            .cardMotion("))
        assertTrue(box.contains(".then(modifier)"))
        assertFalse(box.contains("modifier.cardMotion("))
    }

    @Test fun animationV2SpringUnchanged() {
        val s = read(
            "ui/src/main/java/com/neo/novastream/ui/Components.kt",
        )
        assertTrue(s.contains("dampingRatio = 0.42f"))
        assertTrue(s.contains("stiffness = 240f"))
    }
}

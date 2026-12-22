package com.neo.novastream

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class V219ZeroStutterTest {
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

    @Test fun browseDoesNotRenderRoomPaging() {
        val s = read("app/src/main/java/com/neo/novastream/ui/Screens.kt")
        assertFalse(s.contains("pagingSnapshot"))
        assertTrue(s.contains("Room Paging over the"))
    }

    @Test fun syncGenerationGuardIsReal() {
        val s = read(
            "feature/sync/src/main/java/com/neo/novastream/ui/SyncViewModel.kt",
        )
        assertTrue(s.contains("val startGeneration = generation"))
        assertFalse(s.contains("val generation = generation"))
    }
}

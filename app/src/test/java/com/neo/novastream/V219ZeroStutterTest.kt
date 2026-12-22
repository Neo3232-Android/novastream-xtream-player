package com.neo.novastream

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class V219ZeroStutterTest {
    private fun read(path: String): String =
        listOf(File(path), File("../$path"), File("../../$path"))
            .first { it.exists() }.readText()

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

package com.neo.novastream

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Actor A Pill pickers: one connected expanding surface. */
class ActorConnectedPickerTest {
    private fun root(): File {
        var dir: File? = File(System.getProperty("user.dir"))
        while (dir != null) {
            if (File(dir, "app/build.gradle.kts").exists()) return dir
            dir = dir.parentFile
        }
        error("repo root not found")
    }

    @Test
    fun connectedPickerSpec() {
        val src = File(
            root(),
            "app/src/main/java/com/neo/novastream/ui/FeatureScreens.kt",
        ).readText()
        assertTrue(src.contains("ActorConnectedPicker"))
        assertTrue(src.contains("ONE connected surface"))
        assertTrue(src.contains("openPicker == \"type\""))
        assertTrue(src.contains("openPicker == \"sort\""))
        assertTrue(src.contains("\"match\" to \"Best match\""))
        assertTrue(src.contains("\"rating\" to \"Top rated\""))
        assertTrue(src.contains("visibleCount = 90"))
        assertTrue(src.contains("animateContentSize"))
        assertTrue(src.contains("rotationZ = chevron"))
        // No floating dropdown menu for actor filters.
        val actor = src.substringAfter("fun ActorScreen")
            .substringBefore("fun MyListScreen")
        assertFalse(actor.contains("DropdownMenu"))
    }
}

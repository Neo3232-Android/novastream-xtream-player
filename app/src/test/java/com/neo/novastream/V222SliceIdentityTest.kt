package com.neo.novastream

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class V222SliceIdentityTest {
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

    @Test fun slicesUseIdentityEquality() {
        val s = read(
            "app/src/main/java/com/neo/novastream/ui/StateSlices.kt",
        )
        assertFalse(s.contains("data class HomeSlice"))
        assertFalse(s.contains("data class BrowseSlice"))
        assertTrue(s.contains("fun HomeSlice.sameAs"))
        assertTrue(s.contains("catalog === other.catalog"))
        val vm = read(
            "app/src/main/java/com/neo/novastream/ui/AppViewModel.kt",
        )
        assertTrue(vm.contains("distinctUntilChanged { a, b -> a.sameAs(b) }"))
    }

    @Test fun homeOuterItemsKeyed() {
        val s = read(
            "app/src/main/java/com/neo/novastream/ui/Screens.kt",
        )
        for (key in listOf(
            "home_hero", "home_account", "home_counts",
            "home_live_now", "continue_header", "continue_row",
            "mylist_header", "mylist_row",
            "recent_added_header", "recent_added_row",
            "top_rated_header", "top_rated_row",
        )) {
            assertTrue(key, s.contains("key = \"$key\""))
        }
    }
}

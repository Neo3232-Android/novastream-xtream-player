package com.neo.novastream

import com.neo.novastream.data.CacheBudget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CacheBudgetTest {
    private fun file(name: String, mb: Long, modified: Long) =
        CacheBudget.CacheFileInfo(name, mb * 1024 * 1024, modified)

    @Test fun combinedBudgetIsAbout150Mb() {
        val total = CacheBudget.IMAGE_DISK_BYTES +
            CacheBudget.CATALOG_TOTAL_BYTES
        assertEquals(150L * 1024 * 1024, total)
    }

    @Test fun trimsOldestFirstUntilUnderCap() {
        val files = listOf(
            file("catalog_new.json", 30, modified = 300),
            file("catalog_old.json", 30, modified = 100),
            file("catalog_mid.json", 30, modified = 200),
        )
        val doomed = CacheBudget.selectFilesToTrim(
            files, capBytes = 50L * 1024 * 1024, keepName = "catalog_new.json",
        )
        assertEquals(listOf("catalog_old.json", "catalog_mid.json"), doomed)
    }

    @Test fun neverTrimsActiveProfileEvenIfItAloneExceedsCap() {
        val files = listOf(
            file("catalog_active.json", 80, modified = 100),
            file("catalog_other.json", 10, modified = 200),
        )
        val doomed = CacheBudget.selectFilesToTrim(
            files, capBytes = 50L * 1024 * 1024,
            keepName = "catalog_active.json",
        )
        assertEquals(listOf("catalog_other.json"), doomed)
    }

    @Test fun underCapTrimsNothing() {
        val files = listOf(file("catalog_a.json", 10, modified = 1))
        assertTrue(
            CacheBudget.selectFilesToTrim(
                files, CacheBudget.CATALOG_TOTAL_BYTES, keepName = null,
            ).isEmpty()
        )
    }
}

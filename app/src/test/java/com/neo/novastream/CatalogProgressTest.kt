package com.neo.novastream

import com.neo.novastream.data.CatalogProgress
import org.junit.Assert.assertEquals
import org.junit.Test

class CatalogProgressTest {

    @Test
    fun `content length gives exact percent capped at 99`() {
        assertEquals(0, CatalogProgress.percent(0, 1000, 0))
        assertEquals(50, CatalogProgress.percent(500, 1000, 0))
        assertEquals(99, CatalogProgress.percent(1000, 1000, 0))
    }

    @Test
    fun `missing length uses persisted estimate`() {
        assertEquals(25, CatalogProgress.percent(250, -1, 1000))
        assertEquals(99, CatalogProgress.percent(5000, -1, 1000))
    }

    @Test
    fun `received past compressed length falls back to estimate`() {
        // Gzipped body: counter sees decompressed bytes > Content-Length.
        assertEquals(60, CatalogProgress.percent(1200, 800, 2000))
    }

    @Test
    fun `estimate prefers persisted then previous count then default`() {
        assertEquals(123L, CatalogProgress.estimate("series", 123, 999))
        assertEquals(12_000L, CatalogProgress.estimate("series", 0, 10))
        assertEquals(20L * 1024 * 1024, CatalogProgress.estimate("series", 0, 0))
    }
}

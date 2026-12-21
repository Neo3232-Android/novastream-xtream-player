package com.neo.novastream

import com.neo.novastream.data.ContentType
import com.neo.novastream.data.DownloadEntry
import com.neo.novastream.data.StreamItem
import com.neo.novastream.ui.CatalogViewModel
import com.neo.novastream.ui.DownloadsViewModel
import com.neo.novastream.ui.MetadataViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuditBatch5Test {
    private fun entry(id: Long, paused: Boolean = false, size: Long = 0) =
        DownloadEntry(
            downloadId = id, title = "T$id", fileName = "t$id.mkv",
            sizeBytes = size, paused = paused,
        )

    @Test fun downloadQueuePersistence() {
        val entries = listOf(entry(-1, paused = true), entry(-2), entry(5))
        assertEquals(setOf(-1L), DownloadsViewModel.restoredPausedIds(entries))
        val marked = DownloadsViewModel.markPaused(entries, -2, true)
        assertTrue(marked[1].paused)
        // Interrupted by process death -> paused; active/completed untouched.
        val restored = DownloadsViewModel.markInterruptedAsPaused(
            listOf(entry(-1), entry(-2), entry(-3, size = 100), entry(7)),
            activeIds = setOf(-2L),
            completedIds = emptySet(),
        )
        assertTrue(restored[0].paused)
        assertFalse(restored[1].paused)
        assertFalse(restored[2].paused)
        assertFalse(restored[3].paused)
    }

    @Test fun catalogLoadGuardExtraction() {
        val vm = CatalogViewModel()
        val gen = vm.beginLoad()
        assertTrue(vm.isCurrent(gen))
        vm.invalidate()
        assertFalse(vm.isCurrent(gen))
    }

    @Test fun metadataPrefetchQueue() {
        val vm = MetadataViewModel(keyOf = { it.id }, capacity = 2, maxWorkers = 1)
        fun item(id: String) = StreamItem(id = id, name = id, type = ContentType.SERIES)
        assertTrue(vm.enqueue(item("1"), alreadyInFlight = false))
        assertFalse(vm.enqueue(item("2"), alreadyInFlight = false))
        assertFalse(vm.enqueue(item("2"), alreadyInFlight = false))
        assertFalse(vm.enqueue(item("3"), alreadyInFlight = true))
        vm.enqueue(item("3"), alreadyInFlight = false) // drops oldest "1"
        assertEquals(2, vm.queuedCount())
        assertEquals("3", vm.poll()?.id) // newest first
        assertEquals("2", vm.poll()?.id)
        assertEquals(null, vm.poll())
    }
}

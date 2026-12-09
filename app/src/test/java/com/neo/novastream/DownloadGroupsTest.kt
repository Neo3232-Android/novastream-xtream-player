package com.neo.novastream

import com.neo.novastream.data.ContentType
import com.neo.novastream.data.DownloadEntry
import com.neo.novastream.data.DownloadGroups
import org.junit.Assert.assertEquals
import org.junit.Test

/** v1.2.23: downloads grouped by title, poster cards + episode page. */
class DownloadGroupsTest {

    private fun ep(id: Long, title: String, created: Long) = DownloadEntry(
        downloadId = id, title = title, fileName = "$id.mkv",
        createdAt = created, poster = "still.jpg",
        itemId = "42", type = ContentType.SERIES,
    )

    @Test
    fun `episodes group under series title sorted`() {
        val groups = DownloadGroups.group(
            listOf(
                ep(2, "Love Death + Robots — S1 E6 WHEN THE YOGURT TOOK OVER", 200),
                ep(1, "Love Death + Robots — S1 E1 SONNIE'S EDGE", 100),
                DownloadEntry(
                    downloadId = 3, title = "Extraction", fileName = "e.mkv",
                    createdAt = 300, itemId = "7", type = ContentType.VOD,
                ),
            )
        ) { "series-poster.jpg" }
        assertEquals(2, groups.size)
        val series = groups.first { it.type == ContentType.SERIES }
        assertEquals("Love Death + Robots", series.title)
        assertEquals("series-poster.jpg", series.poster)
        assertEquals(listOf(1L, 2L), series.entries.map { it.downloadId })
        assertEquals("S1 E6", DownloadGroups.episodeLabel(series.entries[1]))
        assertEquals(
            "WHEN THE YOGURT TOOK OVER",
            DownloadGroups.episodeName(series.entries[1]),
        )
    }
}

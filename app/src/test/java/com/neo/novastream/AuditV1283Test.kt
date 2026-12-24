package com.neo.novastream

import com.neo.novastream.data.BackupMerge
import com.neo.novastream.data.CastIndexEntry
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.FavItem
import com.neo.novastream.data.HistoryItem
import com.neo.novastream.data.Profile
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.Visibility
import com.neo.novastream.player.Dlna
import com.neo.novastream.player.RebuildPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Audit v1.2.83: backup remap, parental cast fallback, DLNA
 *  progress parsing, player rebuild position, search cancellation. */
class AuditV1283Test {

    // ---- Backup import profile remap ----

    @Test fun backupRemapsInvalidProfileIdAndItsRows() {
        val existing = listOf(
            Profile(id = "11111111-1111-1111-1111-111111111111", name = "Mine"),
        )
        val imported = listOf(
            Profile(id = "../evil", name = "Imported", passwordEnc = "planted"),
            Profile(id = "11111111-1111-1111-1111-111111111111", name = "Dup"),
            Profile(id = "../evil", name = "Dup invalid"),
        )
        var counter = 0
        val merge = BackupMerge.mergeProfiles(existing, imported, newId = {
            "22222222-2222-2222-2222-22222222222${counter++}"
        })
        assertEquals(1, merge.added)
        assertEquals(2, merge.profiles.size)
        val finalId = merge.idMap["../evil"]
        assertEquals("22222222-2222-2222-2222-222222222220", finalId)
        // Imported password never planted.
        assertEquals("", merge.profiles[1].passwordEnc)

        val favorites = BackupMerge.remapFavorites(
            listOf(
                FavItem("../evil", ContentType.VOD, "1", "A"),
                FavItem(
                    "11111111-1111-1111-1111-111111111111",
                    ContentType.VOD, "2", "B",
                ),
                FavItem("unknown-profile", ContentType.VOD, "3", "Orphan"),
            ),
            merge.idMap,
            existing.map { it.id }.toSet(),
        )
        assertEquals(listOf(finalId, existing[0].id), favorites.map { it.profileId })

        val history = BackupMerge.remapHistory(
            listOf(HistoryItem("../evil", ContentType.VOD, "1", "A")),
            merge.idMap,
            existing.map { it.id }.toSet(),
        )
        assertEquals(finalId, history.single().profileId)
    }

    @Test fun backupKeepsValidUuidProfile() {
        val merge = BackupMerge.mergeProfiles(
            emptyList(),
            listOf(Profile(id = "33333333-3333-3333-3333-333333333333", name = "P")),
        )
        assertEquals(1, merge.added)
        assertEquals(
            "33333333-3333-3333-3333-333333333333",
            merge.profiles.single().id,
        )
    }

    // ---- Parental cast-index fallback ----

    private fun castEntry(
        itemId: String,
        name: String,
        isAdult: Boolean?,
        categoryId: String = "",
    ) = CastIndexEntry(
        profileId = "p1",
        personKey = CatalogQuery.personKey("Jane Actor"),
        personName = "Jane Actor",
        itemType = ContentType.VOD,
        itemId = itemId,
        itemName = name,
        categoryId = categoryId,
        isAdult = isAdult,
    )

    @Test fun castEntryVisibilityFailsClosedForLegacyAndAdult() {
        // Adult-category title, innocuous name, snapshot says adult.
        assertFalse(
            Visibility.isCastEntryVisible(
                castEntry("1", "Quiet Nights", isAdult = true),
                hideAdult = true, hiddenKeys = emptySet(),
            )
        )
        // Legacy entry, no snapshot: unproven, hidden while locked.
        assertFalse(
            Visibility.isCastEntryVisible(
                castEntry("2", "Quiet Nights", isAdult = null),
                hideAdult = true, hiddenKeys = emptySet(),
            )
        )
        // Proven non-adult shows; everything shows when unlocked.
        assertTrue(
            Visibility.isCastEntryVisible(
                castEntry("3", "Quiet Nights", isAdult = false),
                hideAdult = true, hiddenKeys = emptySet(),
            )
        )
        assertTrue(
            Visibility.isCastEntryVisible(
                castEntry("1", "Quiet Nights", isAdult = true),
                hideAdult = false, hiddenKeys = emptySet(),
            )
        )
        // Hidden category applies even when unlocked.
        assertFalse(
            Visibility.isCastEntryVisible(
                castEntry("4", "Family Film", isAdult = false, categoryId = "9"),
                hideAdult = false,
                hiddenKeys = setOf(Visibility.hiddenKey(ContentType.VOD, "9")),
            )
        )
    }

    @Test fun actorTitlesFallbackDoesNotLeakAdultOrLegacy() {
        val index = listOf(
            castEntry("1", "Quiet Nights", isAdult = true),
            castEntry("2", "Old Legacy Film", isAdult = null),
            castEntry("3", "Family Film", isAdult = false),
        )
        val locked = CatalogQuery.actorTitles(
            index = index,
            profileId = "p1",
            personName = "Jane Actor",
            catalogItems = emptyList(),
            hideAdult = true,
            peopleIndex = CatalogQuery.buildPeopleIndex(
                com.neo.novastream.data.Catalog(),
            ),
        )
        assertEquals(listOf("Family Film"), locked.map { it.name })

        val unlocked = CatalogQuery.actorTitles(
            index = index,
            profileId = "p1",
            personName = "Jane Actor",
            catalogItems = emptyList(),
            hideAdult = false,
            peopleIndex = CatalogQuery.buildPeopleIndex(
                com.neo.novastream.data.Catalog(),
            ),
        )
        assertEquals(3, unlocked.size)
    }

    @Test fun mergeCastIndexPreservesParentalSnapshot() {
        val withSnapshot = castEntry("1", "Quiet Nights", isAdult = true, categoryId = "7")
            .copy(updatedAt = 100)
        val legacyNewer = castEntry("1", "Quiet Nights", isAdult = null)
            .copy(updatedAt = 200)
        val merged = CatalogQuery.mergeCastIndex(
            listOf(withSnapshot), listOf(legacyNewer),
        )
        assertEquals(true, merged.single().isAdult)
        assertEquals("7", merged.single().categoryId)
    }

    // ---- DLNA progress parsing ----

    @Test fun dlnaParsesFractionalRelTimeAndDuration() {
        val xml = "<RelTime>0:12:34.500</RelTime>" +
            "<TrackDuration>1:02:03.000</TrackDuration>"
        assertEquals(754_500L, Dlna.parsePositionMs(xml))
        assertEquals(3_723_000L, Dlna.parseDurationMs(xml))
        assertEquals(754_000L, Dlna.parsePositionMs("<RelTime>0:12:34</RelTime>"))
        assertEquals(
            0L,
            Dlna.parsePositionMs("<RelTime>NOT_IMPLEMENTED</RelTime>"),
        )
        assertEquals(0L, Dlna.parseUpnpTimeMs(""))
        assertEquals(0L, Dlna.parseUpnpTimeMs("12:34"))
    }

    // ---- Player rebuild position ----

    @Test fun rebuildPositionRules() {
        // Explicit capture wins, including a real restart at 0.
        assertEquals(1_800_000L, RebuildPosition.startMs(1_800_000, 5, 60, false))
        assertEquals(0L, RebuildPosition.startMs(0, 0, 1_800_000, false))
        // Buffer/UA rebuild: current ticker position, not resume point.
        assertEquals(900_000L, RebuildPosition.startMs(-1, 900_000, 60_000, false))
        // Not started yet: original resume point.
        assertEquals(60_000L, RebuildPosition.startMs(-1, 0, 60_000, false))
        // Live rejoins at the edge without an explicit capture.
        assertEquals(0L, RebuildPosition.startMs(-1, 900_000, 0, true))
        assertEquals(5_000L, RebuildPosition.startMs(5_000, 900_000, 0, true))
    }

    // ---- Search cancellation ----

    @Test fun smartSearchStopsWhenCancelled() {
        val items = (1..5_000).map {
            StreamItem(id = "$it", name = "Movie Number $it", type = ContentType.VOD)
        }
        var checks = 0
        val cancelled = CatalogQuery.smartSearch(
            items, "movie", hideAdult = false,
            shouldContinue = { ++checks < 3 },
        )
        assertTrue(cancelled.isEmpty())
        assertTrue(checks >= 3)

        val complete = CatalogQuery.smartSearch(
            items, "movie", hideAdult = false,
        )
        assertTrue(complete.isNotEmpty())
    }

    @Test fun searchFilteredAndFilterAndSortStopWhenCancelled() {
        val items = (1..5_000).map {
            StreamItem(id = "$it", name = "Movie Number $it", type = ContentType.VOD)
        }
        assertTrue(
            CatalogQuery.searchFiltered(
                items, "movie", hideAdult = false,
                shouldContinue = { false },
            ).isEmpty()
        )
        assertTrue(
            CatalogQuery.filterAndSort(
                items, null, "movie",
                com.neo.novastream.data.SortMode.NAME,
                hideAdult = false,
                shouldContinue = { false },
            ).isEmpty()
        )
    }

    @Test
    fun dlnaSamsungMkvMimeAndFlags() {
        // Samsung advertises MKV as video/x-mkv, not x-matroska.
        assertEquals(
            "video/x-mkv",
            Dlna.mimeFor("http://s/movie/u/p/1.mkv", "mkv"),
        )
        val info = Dlna.protocolInfoFor("http://s/1.mkv", "mkv")
        assertTrue(info.contains("video/x-mkv"))
        assertTrue(info.contains("DLNA.ORG_OP=11"))
        assertTrue(info.contains("DLNA.ORG_FLAGS="))
        val live = Dlna.protocolInfoFor("http://s/1.ts", "ts", isLive = true)
        assertTrue(live.contains("DLNA.ORG_OP=01"))
        assertTrue(live.contains("DLNA.ORG_PN=MPEG_TS_HD_NA_ISO"))
        val didl = Dlna.didlMetadata(
            "http://s/1.mkv", "mkv", "Hershey", "",
            durationMs = 6_474_000L,
        )
        assertTrue(didl.contains("object.item.videoItem.movie"))
        assertTrue(didl.contains("duration=\"1:47:54.000\""))
        assertTrue(didl.contains("video/x-mkv"))
    }

    @Test
    fun dlnaSinkProtocolInfoChoice() {
        val xml = "<Sink>http-get:*:video/mp4:DLNA.ORG_PN=AVC_MP4," +
            "http-get:*:video/x-mkv:*</Sink>"
        val sink = Dlna.parseSinkProtocolInfo(xml)
        assertEquals(2, sink.size)
        // Mirrored TV string, OP upgraded to 11 (time+byte seek)
        // so Samsung stops rejecting REL_TIME Seek (v1.2.97).
        assertEquals(
            "http-get:*:video/x-mkv:*;DLNA.ORG_OP=11",
            Dlna.chooseProtocolInfo(sink, "http://s/1.mkv", "mkv"),
        )
        // No advertised match: constructed Samsung-safe value.
        assertTrue(
            Dlna.chooseProtocolInfo(
                emptyList(), "http://s/1.mkv", "mkv",
            ).contains("video/x-mkv")
        )
        assertEquals(
            "PLAYING",
            Dlna.parseTransportState(
                "<CurrentTransportState>PLAYING</CurrentTransportState>"
            ),
        )
        assertEquals(
            "ERROR_OCCURRED",
            Dlna.parseTransportStatus(
                "<CurrentTransportStatus>ERROR_OCCURRED" +
                    "</CurrentTransportStatus>"
            ),
        )
    }
}

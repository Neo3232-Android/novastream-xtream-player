package com.neo.novastream

import com.neo.novastream.data.Catalog
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.CatalogReconcile
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.ContinueItem
import com.neo.novastream.data.FavItem
import com.neo.novastream.data.HistoryItem
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.Visibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogReconcileTest {

    private fun movie(
        id: String,
        name: String,
        year: String = "2026",
        canonicalId: String = "",
        ext: String = "mkv",
        added: Long = 0L,
    ) = StreamItem(
        id = id,
        name = name,
        type = ContentType.VOD,
        ext = ext,
        releaseDate = year,
        canonicalId = canonicalId,
        added = added,
    )

    private fun resolver(
        catalog: Catalog,
        refs: List<CatalogReconcile.Ref>,
    ) = CatalogReconcile.Resolver(
        catalog, CatalogQuery.itemIndex(catalog),
        hideAdult = false, hiddenKeys = emptySet(), refs = refs,
    )

    @Test fun featuredReuploadReplacesRemovedCopyByTitle() {
        // Mohammed's exact case: Featured held the removed copy,
        // Movies had the working re-upload under a new id.
        val stale = movie("old", "Avengers: Doomsday 2026 FHD")
        val current = movie("new", "Avengers: Doomsday 2026 FHD", added = 99)
        val catalog = Catalog(vod = listOf(current))
        val result = resolver(catalog, listOf(CatalogReconcile.ref(stale)))
            .resolveItems(listOf(stale))
        assertEquals(listOf("new"), result.items.map { it.id })
        assertEquals(1, result.replaced)
        assertEquals(0, result.purged)
        assertTrue(result.changed)
    }

    @Test fun canonicalIdWinsOverRenamedTitle() {
        val stale = movie(
            "old", "Old Panel Name", canonicalId = "imdb:tt1234567",
        )
        val current = movie(
            "new", "Completely Renamed", canonicalId = "imdb:tt1234567",
        )
        val catalog = Catalog(vod = listOf(current))
        val result = resolver(catalog, listOf(CatalogReconcile.ref(stale)))
            .resolveItems(listOf(stale))
        assertEquals(listOf("new"), result.items.map { it.id })
    }

    @Test fun removedTitleWithNoReplacementPurges() {
        val stale = movie("old", "Gone Movie 2026")
        val catalog = Catalog(vod = listOf(movie("x", "Other Movie 2026")))
        val result = resolver(catalog, listOf(CatalogReconcile.ref(stale)))
            .resolveItems(listOf(stale))
        assertTrue(result.items.isEmpty())
        assertEquals(1, result.purged)
    }

    @Test fun reusedIdForDifferentTitleIsStale() {
        val stale = movie("7", "Avengers: Doomsday 2026")
        val reused = movie("7", "Some Other Film 2026")
        val replacement = movie("9", "Avengers: Doomsday 2026")
        val catalog = Catalog(vod = listOf(reused, replacement))
        val result = resolver(catalog, listOf(CatalogReconcile.ref(stale)))
            .resolveItems(listOf(stale))
        assertEquals(listOf("9"), result.items.map { it.id })
    }

    @Test fun exactCurrentUsesCatalogObjectNotPersistedCopy() {
        val persisted = movie("7", "Avengers: Doomsday 2026", ext = "mp4")
        val current = movie("7", "Avengers: Doomsday 2026 FHD", ext = "mkv")
        val catalog = Catalog(vod = listOf(current))
        val result = resolver(catalog, listOf(CatalogReconcile.ref(persisted)))
            .resolveItems(listOf(persisted))
        assertEquals("mkv", result.items.single().ext)
        assertEquals(0, result.replaced)
        assertEquals(0, result.purged)
    }

    @Test fun ambiguousRemakeIsNotGuessed() {
        val stale = StreamItem(
            id = "old", name = "Dune", type = ContentType.VOD,
        )
        val catalog = Catalog(
            vod = listOf(
                movie("a", "Dune", year = "1984"),
                movie("b", "Dune", year = "2021"),
            ),
        )
        val result = resolver(catalog, listOf(CatalogReconcile.ref(stale)))
            .resolveItems(listOf(stale))
        assertTrue(result.items.isEmpty())
        assertEquals(1, result.purged)
    }

    @Test fun yearDisambiguatesRemake() {
        val stale = movie("old", "Dune 2021", year = "2021")
        val catalog = Catalog(
            vod = listOf(
                movie("a", "Dune 1984 FHD", year = "1984"),
                movie("b", "Dune 2021 FHD", year = "2021"),
            ),
        )
        val result = resolver(catalog, listOf(CatalogReconcile.ref(stale)))
            .resolveItems(listOf(stale))
        assertEquals(listOf("b"), result.items.map { it.id })
    }

    @Test fun continueRemapsPreservingResume() {
        val row = ContinueItem(
            profileId = "p1",
            key = "VOD_old_",
            title = "Avengers: Doomsday 2026",
            type = ContentType.VOD,
            itemId = "old",
            ext = "mp4",
            positionMs = 123_456,
            durationMs = 7_200_000,
            updatedAt = 10,
        )
        val catalog = Catalog(
            vod = listOf(movie("new", "Avengers: Doomsday 2026 FHD")),
        )
        val (rows, changed) = resolver(
            catalog, listOf(CatalogReconcile.ref(row)),
        ).remapContinue(listOf(row), "p1")
        assertTrue(changed)
        assertEquals("new", rows.single().itemId)
        assertEquals("VOD_new_", rows.single().key)
        assertEquals(123_456L, rows.single().positionMs)
        assertEquals("mkv", rows.single().ext)
    }

    @Test fun seriesContinueClearsOldEpisodeId() {
        val row = ContinueItem(
            profileId = "p1",
            key = "SERIES_old_ep1",
            title = "Breaking Bad — S2 E5",
            type = ContentType.SERIES,
            itemId = "old",
            episodeId = "ep1",
            positionMs = 60_000,
            durationMs = 3_000_000,
            updatedAt = 10,
        )
        val current = StreamItem(
            id = "new",
            name = "Breaking Bad",
            type = ContentType.SERIES,
            releaseDate = "2008",
            canonicalId = "imdb:tt0903747",
        )
        val catalog = Catalog(series = listOf(current))
        val (rows, changed) = resolver(
            catalog, listOf(CatalogReconcile.ref(row)),
        ).remapContinue(listOf(row), "p1")
        assertTrue(changed)
        assertEquals("new", rows.single().itemId)
        assertEquals("", rows.single().episodeId)
        assertEquals("Breaking Bad — S2 E5", rows.single().title)
        assertEquals("imdb:tt0903747", rows.single().canonicalId)
    }

    @Test fun staleContinueHiddenUntilRemapped() {
        val row = ContinueItem(
            profileId = "p1",
            key = "VOD_old_",
            title = "Avengers: Doomsday 2026",
            type = ContentType.VOD,
            itemId = "old",
            positionMs = 60_000,
            durationMs = 7_200_000,
        )
        val catalog = Catalog(
            vod = listOf(movie("new", "Avengers: Doomsday 2026")),
        )
        val index = CatalogQuery.itemIndex(catalog)
        // Before remap: hidden, never a dead play.
        assertTrue(
            Visibility.visibleContinue(
                listOf(row), "p1", index, false, emptySet(),
            ).isEmpty(),
        )
        // Pre-catalog paint still shows it.
        assertEquals(
            1,
            Visibility.visibleContinue(
                listOf(row), "p1", emptyMap(), false, emptySet(),
            ).size,
        )
        val (rows, _) = resolver(catalog, listOf(CatalogReconcile.ref(row)))
            .remapContinue(listOf(row), "p1")
        assertEquals(
            1,
            Visibility.visibleContinue(
                rows, "p1", index, false, emptySet(),
            ).size,
        )
    }

    @Test fun historyAndFavoritesRemap() {
        val history = HistoryItem(
            profileId = "p1", type = ContentType.VOD, itemId = "old",
            name = "Avengers: Doomsday 2026", watchedAt = 5,
        )
        val favorite = FavItem(
            profileId = "p1", type = ContentType.VOD, itemId = "old",
            name = "Avengers: Doomsday 2026", addedAt = 5,
        )
        val catalog = Catalog(
            vod = listOf(movie("new", "Avengers: Doomsday 2026")),
        )
        val resolver = resolver(
            catalog,
            listOf(
                CatalogReconcile.ref(history),
                CatalogReconcile.ref(favorite),
            ),
        )
        val (historyRows, historyChanged) =
            resolver.remapHistory(listOf(history), "p1")
        val (favoriteRows, favoriteChanged) =
            resolver.remapFavorites(listOf(favorite), "p1")
        assertTrue(historyChanged)
        assertTrue(favoriteChanged)
        assertEquals("new", historyRows.single().itemId)
        assertEquals("new", favoriteRows.single().itemId)
    }

    @Test fun otherProfileRowsUntouched() {
        val row = ContinueItem(
            profileId = "other",
            key = "VOD_old_",
            title = "Avengers: Doomsday 2026",
            type = ContentType.VOD,
            itemId = "old",
            positionMs = 60_000,
            durationMs = 7_200_000,
        )
        val catalog = Catalog(
            vod = listOf(movie("new", "Avengers: Doomsday 2026")),
        )
        val (rows, changed) = resolver(
            catalog, listOf(CatalogReconcile.ref(row)),
        ).remapContinue(listOf(row), "p1")
        assertFalse(changed)
        assertEquals("old", rows.single().itemId)
    }
}

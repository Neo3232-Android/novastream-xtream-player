package com.neo.novastream

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.neo.novastream.data.CastIndexEntry
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.FilmographyCacheEntry
import com.neo.novastream.data.Store
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Cache DataStore split round-trip on a real Android runtime:
 * disposable caches save/read through the cache store while the
 * public Store API stays unchanged.
 */
@RunWith(AndroidJUnit4::class)
class StoreCacheSplitTest {
    @Test fun cacheValuesRoundTrip() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = Store(context)
        try {
            store.saveImdbRatings(mapOf("tt-test|2024" to "8.5"))
            assertEquals(
                "8.5",
                store.imdbRatings.first()["tt-test|2024"],
            )
            store.saveFilmography(
                mapOf(
                    "actor" to FilmographyCacheEntry(
                        qid = "Q1", fetchedAt = 123L,
                    ),
                ),
            )
            assertEquals("Q1", store.filmography.first()["actor"]?.qid)
            store.saveCastIndex(
                listOf(
                    CastIndexEntry(
                        profileId = "p1", personKey = "actor",
                        personName = "Actor", itemType = ContentType.VOD,
                        itemId = "42", itemName = "Title",
                    ),
                ),
            )
            assertEquals(
                "42",
                store.castIndex.first().firstOrNull()?.itemId,
            )
        } finally {
            store.saveImdbRatings(emptyMap())
            store.saveFilmography(emptyMap())
            store.saveCastIndex(emptyList())
        }
    }
}

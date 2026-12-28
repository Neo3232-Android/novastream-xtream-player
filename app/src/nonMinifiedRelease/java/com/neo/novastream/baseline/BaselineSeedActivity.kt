package com.neo.novastream.baseline

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.widget.TextView
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.ArtRecordStore
import com.neo.novastream.data.ArtRecords
import com.neo.novastream.data.CastMember
import com.neo.novastream.data.Catalog
import com.neo.novastream.data.Category
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.ContinueItem
import com.neo.novastream.data.Episode
import com.neo.novastream.data.FavItem
import com.neo.novastream.data.HistoryItem
import com.neo.novastream.data.HomeSnapshot
import com.neo.novastream.data.ImdbRatings
import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.Profile
import com.neo.novastream.data.ProfileType
import com.neo.novastream.data.SeriesDetail
import com.neo.novastream.data.Store
import com.neo.novastream.data.StreamItem
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer

/**
 * Deterministic fake-data seed for Baseline Profile generation.
 *
 * Lives ONLY in the nonMinifiedRelease variant (never shipped):
 * the generator launches it once, it writes a fake M3U profile +
 * catalog cache + Home snapshot + rating/cast/series caches via
 * the app's own [Store] APIs, then shows SEEDED. With
 * autoRefresh="Manual only" and a cached catalog present, the
 * app reaches the real logged-in Home/detail/search screens with
 * no server, no credentials and no catalog network — so the
 * profile covers poster scrolling and title details, not the
 * login form. Everything is hardcoded fake; no intent extras.
 */
class BaselineSeedActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val label = TextView(this).apply { text = "SEEDING" }
        setContentView(label)
        CoroutineScope(Dispatchers.Main).launch {
            runCatching { withContext(Dispatchers.IO) { seed() } }
                .onSuccess { label.text = "SEEDED" }
                .onFailure {
                    android.util.Log.e("BaselineSeed", "seed failed", it)
                    label.text = "SEED-ERROR ${it.javaClass.simpleName}: ${it.message}"
                }
        }
    }

    private suspend fun seed() {
        val store = Store(this)
        val posters = writePosters()
        fun poster(i: Int) = posters[i % posters.size]
        val genres = listOf(
            "Action", "Drama", "Comedy", "Thriller", "Science Fiction",
            "Romance", "Crime", "Animation", "Horror", "Adventure",
        )
        val now = System.currentTimeMillis()
        fun cast(seed: Int): List<CastMember> = (0 until 8).map { j ->
            CastMember(
                name = "Actor ${(seed * 7 + j * 13) % 240}",
                character = "Character $j",
                photoUrl = poster(seed + j),
            )
        }
        fun movie(i: Int): StreamItem {
            val year = 1995 + (i % 31)
            return StreamItem(
                id = "bm$i",
                name = "Baseline Movie %04d".format(i),
                icon = poster(i),
                categoryId = "vod${i % 6}",
                type = ContentType.VOD,
                ext = "mp4",
                rating = 5.0 + (i % 45) / 10.0,
                added = now - i * 3_600_000L,
                plot = "A deterministic fake plot for baseline " +
                    "profiling. ".repeat(6),
                cast = cast(i).joinToString(", ") { it.name },
                castMembers = cast(i),
                director = "Director ${i % 60}",
                genre = genres[i % genres.size] + " / " +
                    genres[(i + 3) % genres.size],
                releaseDate = "$year-01-15",
                durationSecs = 5_400L + (i % 60) * 60L,
                backdrop = poster(i + 5),
                // Local direct URL so the generator can profile
                // player entry without a server or network.
                // Entry/error paths only.
                directUrl = poster(i),
            )
        }
        fun series(i: Int): StreamItem {
            val year = 2005 + (i % 21)
            return StreamItem(
                id = "bs$i",
                name = "Baseline Series %04d".format(i),
                icon = poster(i + 11),
                categoryId = "ser${i % 5}",
                type = ContentType.SERIES,
                ext = "mp4",
                rating = 5.5 + (i % 40) / 10.0,
                added = now - i * 7_200_000L,
                plot = "A deterministic fake series plot. ".repeat(6),
                cast = cast(i + 40).joinToString(", ") { it.name },
                castMembers = cast(i + 40),
                director = "Director ${(i + 9) % 60}",
                genre = genres[(i + 1) % genres.size],
                releaseDate = "$year-03-01",
                backdrop = poster(i + 7),
            )
        }
        fun live(i: Int): StreamItem = StreamItem(
            id = "bl$i",
            name = "Baseline Channel %03d".format(i),
            icon = poster(i + 3),
            categoryId = "live${i % 4}",
            type = ContentType.LIVE,
            added = now - i * 60_000L,
        )
        val vod = (1..900).map(::movie)
        val seriesList = (1..300).map(::series)
        val liveList = (1..200).map(::live)
        val catalog = Catalog(
            liveCategories = (0 until 4).map {
                Category("live$it", "Live Group $it", ContentType.LIVE)
            },
            vodCategories = (0 until 6).map {
                Category("vod$it", "Movie Group $it", ContentType.VOD)
            },
            seriesCategories = (0 until 5).map {
                Category("ser$it", "Series Group $it", ContentType.SERIES)
            },
            live = liveList,
            vod = vod,
            series = seriesList,
            fetchedAt = now,
        )
        val profile = Profile(
            id = PROFILE_ID,
            name = "Baseline",
            type = ProfileType.M3U,
        )
        store.saveProfiles(listOf(profile))
        store.setActiveProfile(PROFILE_ID)
        store.saveSettings(
            AppSettings(
                autoRefresh = "Manual only",
                appLanguage = "en",
            ),
        )
        store.saveCatalogCache(PROFILE_ID, catalog)
        store.saveHomeSnapshot(
            HomeSnapshot(
                profileId = PROFILE_ID,
                catalogFetchedAt = now,
                hero = vod.take(5),
                recentlyAdded = vod.take(20),
                topRated = vod.sortedByDescending { it.rating }.take(20),
                spotlightTitle = "Movie Group 0",
                spotlight = vod.filter { it.categoryId == "vod0" }.take(20),
                counts = listOf(liveList.size, vod.size, seriesList.size),
            ),
        )
        // Rating caches seeded as hits so prefetch needs no network.
        val imdb = LinkedHashMap<String, String>()
        val tmdb = LinkedHashMap<String, String>()
        for (item in vod + seriesList) {
            imdb[ImdbRatings.cacheKey(item)] =
                "%.1f|tt%07d|%s".format(
                    item.rating, item.id.hashCode() and 0xFFFFFF,
                    item.genre.substringBefore(" /"),
                )
            tmdb[ImdbRatings.cacheKey(item)] =
                "%.1f|%s".format(
                    item.rating, item.genre.substringBefore(" /"),
                )
        }
        store.saveImdbRatings(imdb)
        store.saveTmdbRatings(tmdb)
        // Art records seeded as hits (v1.2.317): without
        // them the journey profiled only the pending-
        // decision path, so ArtRecordResolver/Snapshot
        // stayed JIT-only on Mohammed's first scrolls.
        ArtRecordStore(this).upsert(
            (vod + seriesList).map { item ->
                ArtRecords.Record(
                    identityKey = ArtRecords.identityKey(
                        item, PROFILE_ID,
                    ),
                    posterPath = item.icon,
                    backdropPath = item.backdrop,
                    source = ArtRecords.SOURCE_CANONICAL,
                    confidence = 100,
                    resolvedAt = now,
                )
            },
        )
        // TMDB cast cache for the first titles the journey opens.
        val castCache = LinkedHashMap<String, String>()
        for (item in vod.take(60) + seriesList.take(30)) {
            castCache["${item.type}_${item.id}"] = JsonUtil.json
                .encodeToString(
                    ListSerializer(CastMember.serializer()),
                    item.castMembers,
                )
        }
        store.saveTmdbCast(castCache)
        // Fresh series details so episodes paint instantly.
        // Store.saveSeriesDetailCache caps the map at 40
        // entries, so seed exactly the first 40; the journey
        // opens Series 0001 by exact search. Seeding all 300
        // silently truncated and arbitrary grid cards opened
        // with no episodes (no network on the seed profile).
        val firstSeries = seriesList.first()
        fun episodesFor(seriesId: String) = (1..24).map { n ->
            Episode(
                id = "${seriesId}e$n",
                title = "Baseline Episode $n",
                season = 1,
                episodeNum = n,
                plot = "Fake episode plot. ".repeat(4),
                durationSecs = 2_700L,
                icon = poster(n),
                releaseDate = "2024-01-%02d".format((n % 28) + 1),
                rating = 8.0,
            )
        }
        store.saveSeriesDetailCache(
            seriesList.take(40).associate { item ->
                "${PROFILE_ID}_SERIES_${item.id}" to
                    "$now\n" + JsonUtil.json.encodeToString(
                        SeriesDetail.serializer(),
                        SeriesDetail(
                            item = item,
                            seasons = listOf(1),
                            episodes = episodesFor(item.id),
                        ),
                    )
            },
        )
        store.saveFavorites(
            vod.take(6).map {
                FavItem(
                    profileId = PROFILE_ID, type = it.type,
                    itemId = it.id, name = it.name, icon = it.icon,
                    ext = it.ext, addedAt = now,
                    categoryId = it.categoryId,
                )
            },
        )
        store.saveContinue(
            listOf(
                ContinueItem(
                    profileId = PROFILE_ID,
                    key = "SERIES_${firstSeries.id}_bs1e3",
                    title = firstSeries.name,
                    icon = firstSeries.icon,
                    type = ContentType.SERIES,
                    itemId = firstSeries.id,
                    episodeId = "bs1e3",
                    ext = "mp4",
                    positionMs = 600_000L,
                    durationMs = 2_700_000L,
                    updatedAt = now,
                    categoryId = firstSeries.categoryId,
                ),
            ),
        )
        store.saveHistory(
            vod.take(8).map {
                HistoryItem(
                    profileId = PROFILE_ID, type = it.type,
                    itemId = it.id, name = it.name, icon = it.icon,
                    ext = it.ext, watchedAt = now,
                    finished = true,
                    categoryId = it.categoryId,
                )
            },
        )
    }

    /** Small generated PNG posters so Coil decode/crossfade runs. */
    private fun writePosters(): List<String> {
        val dir = File(filesDir, "baseline_posters").apply { mkdirs() }
        val colors = listOf(
            0xFF5B2EE5, 0xFFD6336C, 0xFF0CA6C2, 0xFF2E7D32,
            0xFFEF6C00, 0xFF283593, 0xFF6A1B9A, 0xFF00838F,
        ).map { it.toInt() }
        return (0 until 24).map { i ->
            val file = File(dir, "p$i.png")
            if (!file.exists()) {
                val bitmap = Bitmap.createBitmap(
                    300, 450, Bitmap.Config.ARGB_8888,
                )
                val canvas = Canvas(bitmap)
                canvas.drawColor(colors[i % colors.size])
                val paint = Paint().apply {
                    color = Color.WHITE
                    alpha = 90
                }
                canvas.drawCircle(
                    60f + (i * 37) % 180, 110f + (i * 53) % 220,
                    70f, paint,
                )
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 90, out)
                }
                bitmap.recycle()
            }
            "file://${file.absolutePath}"
        }
    }

    companion object {
        const val PROFILE_ID = "baseline-profile"
    }
}

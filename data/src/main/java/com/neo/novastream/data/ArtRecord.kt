package com.neo.novastream.data

import android.content.Context
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.AndroidSQLiteDriver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Canonical Art Record, batch 1 of 6 (Mohammed approved option B,
 * 2026-12-26 audit): one persisted art record per canonical
 * identity, resolved once in the background, instead of art
 * identity being re-decided per card in the UI.
 *
 * SHADOW in this batch: records fill behind the existing UI and
 * nothing reads them for painting yet, so Home/browse/detail
 * behave exactly as v1.2.262 (Animation v2 untouched). Batch 2
 * switches Home/Featured to single-URL painting from records.
 *
 * Record: {identityKey, posterPath, backdropPath, source,
 * confidence, resolvedAt, version}. TMDB art stores the file
 * path only (URL built per official slot size later); provider
 * art stores its normalized URL. A definitive canonical miss
 * records the provider fallback with a retry date; a transient
 * failure records nothing, so the next session retries.
 */
object ArtRecords {

    /** Bump to re-resolve lazily by priority (old art keeps
     *  painting until the new record lands; batch 2+ applies
     *  records at entry boundaries, never mid-view). */
    const val VERSION = 1

    /** Definitive-miss retry, same 3 days as BackdropArt misses
     *  so a newly released title gains canonical art quickly. */
    const val MISS_RETRY_MS = 3L * 86_400_000L

    /** Distinct identities resolved per catalog publish, same
     *  session cap as RatingPrefetch: a ~60k catalog is never
     *  bulk-scanned in one go; each launch continues. */
    const val SESSION_CAP = 6_000

    const val SOURCE_CANONICAL = "canonical"
    const val SOURCE_SEARCH = "search"
    const val SOURCE_CACHE = "cache"
    const val SOURCE_PROVIDER_MISS = "provider-miss"

    data class Record(
        val identityKey: String,
        val posterPath: String = "",
        val backdropPath: String = "",
        val source: String,
        val confidence: Int,
        val resolvedAt: Long,
        val version: Int = VERSION,
    )

    /**
     * Canonical identity when the provider stamped one (type is
     * part of the key, so a tmdb:movie id on a SERIES entry can
     * never share the movie's record); otherwise the provider
     * item itself (profile + type + id), upgraded to a canonical
     * key automatically when a later catalog copy carries an id.
     */
    fun identityKey(item: StreamItem, profileId: String): String {
        val cid = item.canonicalId.trim().lowercase()
        return if (CanonicalId.isValid(cid)) {
            "cid|${item.type}|$cid"
        } else {
            "provider|$profileId|${item.type}|${item.id}"
        }
    }

    /** TMDB URL -> file path ("/abc.jpg"); anything else keeps
     *  its normalized URL. Junk/null/relative fixed here, once. */
    fun pathOf(url: String, poster: Boolean = true): String {
        val normalized = CatalogQuery.normalizeArtUrl(url, poster)
        val marker = "image.tmdb.org/t/p/"
        val at = normalized.indexOf(marker)
        if (at < 0) return normalized
        val rest = normalized.substring(at + marker.length)
        val slash = rest.indexOf('/')
        return if (slash >= 0) rest.substring(slash) else normalized
    }

    /** One URL per slot: official TMDB sizes only (grid w342,
     *  detail poster w500, backdrop w780, hero w1280, still
     *  w300, thumb w185); provider URLs pass through unchanged. */
    fun urlFor(path: String, tmdbSize: String): String =
        if (path.startsWith("/")) {
            "https://image.tmdb.org/t/p/$tmdbSize$path"
        } else {
            path
        }

    /**
     * Fetch outcome -> record, or null to record nothing.
     * Transient failure is unrecorded by design. A definitive
     * miss falls back to provider art decided here, not in UI —
     * except type-mismatched entries, whose provider art is
     * identity-suspect (franchise grouping) and never recorded.
     */
    fun recordFor(
        item: StreamItem,
        profileId: String,
        result: BackdropArt.FetchResult,
        nowMs: Long,
    ): Record? = when (result) {
        is BackdropArt.FetchResult.Found -> {
            val art = result.art
            if (art.poster.isBlank() && art.backdrop.isBlank()) {
                missRecord(item, profileId, nowMs)
            } else {
                val canonical = CanonicalId.isValid(
                    item.canonicalId.trim().lowercase(),
                ) && !CanonicalId.typeMismatch(
                    item.canonicalId.trim().lowercase(), item.type,
                )
                Record(
                    identityKey = identityKey(item, profileId),
                    posterPath = pathOf(art.poster),
                    backdropPath = pathOf(art.backdrop, poster = false),
                    source = if (canonical) {
                        SOURCE_CANONICAL
                    } else {
                        SOURCE_SEARCH
                    },
                    confidence = if (canonical) 90 else 70,
                    resolvedAt = nowMs,
                )
            }
        }
        BackdropArt.FetchResult.Miss ->
            missRecord(item, profileId, nowMs)
        BackdropArt.FetchResult.TransientFailure -> null
    }

    private fun missRecord(
        item: StreamItem,
        profileId: String,
        nowMs: Long,
    ): Record {
        val suspect = CanonicalId.typeMismatch(
            item.canonicalId.trim().lowercase(), item.type,
        )
        return Record(
            identityKey = identityKey(item, profileId),
            posterPath = if (suspect) "" else pathOf(item.icon),
            backdropPath = if (suspect) {
                ""
            } else {
                pathOf(item.backdrop, poster = false)
            },
            source = SOURCE_PROVIDER_MISS,
            confidence = 30,
            resolvedAt = nowMs,
        )
    }

    /** Seed from art the existing chain already resolved (the
     *  600-entry BackdropArt cache): no network, fills first. */
    fun cacheRecord(
        item: StreamItem,
        profileId: String,
        art: BackdropArt.Art,
        nowMs: Long,
    ): Record? {
        if (art.poster.isBlank() && art.backdrop.isBlank()) return null
        return Record(
            identityKey = identityKey(item, profileId),
            posterPath = pathOf(art.poster),
            backdropPath = pathOf(art.backdrop, poster = false),
            source = SOURCE_CACHE,
            confidence = 70,
            resolvedAt = nowMs,
        )
    }

    /** True when resolving can add something: no record, an old
     *  record version, or a definitive miss past its retry date.
     *  A found record is final for its version. */
    fun needsResolve(record: Record?, nowMs: Long): Boolean {
        if (record == null) return true
        if (record.version < VERSION) return true
        return record.source == SOURCE_PROVIDER_MISS &&
            nowMs - record.resolvedAt >= MISS_RETRY_MS
    }

    data class Plan(
        val items: List<StreamItem>,
        val priorityKeys: Set<String>,
        val totalDistinct: Int,
        val priorityDistinct: Int,
    )

    /**
     * Pure queue plan: priority titles first (Featured/Home/
     * Continue/My List, in the order given), then catalog order
     * (movies then series as published), deduped by identity so
     * quality/Arabic copies share one resolve, LIVE excluded,
     * capped per session. Totals count every distinct identity
     * so coverage % is honest even past the cap.
     */
    fun plan(
        priority: List<StreamItem>,
        vod: List<StreamItem>,
        series: List<StreamItem>,
        profileId: String,
        cap: Int = SESSION_CAP,
    ): Plan {
        val seen = HashSet<String>()
        val priorityKeys = LinkedHashSet<String>()
        val items = ArrayList<StreamItem>()
        fun offer(item: StreamItem, isPriority: Boolean) {
            if (item.type == ContentType.LIVE) return
            val key = identityKey(item, profileId)
            if (isPriority) priorityKeys += key
            if (!seen.add(key)) return
            if (items.size < cap) items += item
        }
        priority.forEach { offer(it, isPriority = true) }
        vod.forEach { offer(it, isPriority = false) }
        series.forEach { offer(it, isPriority = false) }
        return Plan(
            items = items,
            priorityKeys = priorityKeys,
            totalDistinct = seen.size,
            priorityDistinct = priorityKeys.size,
        )
    }

    data class Coverage(
        val resolved: Int,
        val total: Int,
        val priorityResolved: Int,
        val priorityTotal: Int,
    ) {
        val percent: Int
            get() = if (total <= 0) 100 else resolved * 100 / total
        val priorityPercent: Int
            get() = if (priorityTotal <= 0) {
                100
            } else {
                priorityResolved * 100 / priorityTotal
            }

        fun logLine(): String =
            "art-record coverage catalog=$resolved/$total " +
                "($percent%) priority=$priorityResolved/" +
                "$priorityTotal ($priorityPercent%)"
    }

    fun coverage(
        existingKeys: Set<String>,
        plan: Plan,
    ): Coverage = Coverage(
        resolved = existingKeys.size.coerceAtMost(plan.totalDistinct),
        total = plan.totalDistinct,
        priorityResolved = plan.priorityKeys.count {
            it in existingKeys
        },
        priorityTotal = plan.priorityDistinct,
    )
}

@Entity(tableName = "art_records")
data class ArtRecordEntity(
    @PrimaryKey val identityKey: String,
    val posterPath: String,
    val backdropPath: String,
    val source: String,
    val confidence: Int,
    val resolvedAt: Long,
    val version: Int,
) {
    fun toRecord(): ArtRecords.Record = ArtRecords.Record(
        identityKey, posterPath, backdropPath,
        source, confidence, resolvedAt, version,
    )

    companion object {
        fun of(record: ArtRecords.Record): ArtRecordEntity =
            ArtRecordEntity(
                record.identityKey, record.posterPath,
                record.backdropPath, record.source,
                record.confidence, record.resolvedAt, record.version,
            )
    }
}

@Dao
interface ArtRecordDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(records: List<ArtRecordEntity>)

    @Query(
        "SELECT * FROM art_records WHERE identityKey IN (:keys)",
    )
    suspend fun byKeys(keys: List<String>): List<ArtRecordEntity>

    @Query("SELECT identityKey FROM art_records")
    suspend fun allKeys(): List<String>

    @Query("SELECT COUNT(*) FROM art_records")
    suspend fun count(): Int
}

@Database(
    entities = [ArtRecordEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class ArtRecordDatabase : RoomDatabase() {
    abstract fun artRecordDao(): ArtRecordDao
}

/**
 * Per-identity rows in their own database file, sized for the
 * whole catalog (~60k small rows), never one capped map.
 * Separate from the catalog mirror DB so this batch cannot
 * disturb catalog persistence; destructive fallback is safe
 * because records re-resolve from the catalog.
 */
class ArtRecordStore(context: Context) {
    private val db: ArtRecordDatabase by lazy {
        Room.databaseBuilder<ArtRecordDatabase>(
            context = context.applicationContext,
            name = context.applicationContext
                .getDatabasePath("streamora_art.db").absolutePath,
        )
            .setDriver(AndroidSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()
    }
    private val dao get() = db.artRecordDao()

    suspend fun upsert(records: List<ArtRecords.Record>) {
        if (records.isEmpty()) return
        dao.upsert(records.map { ArtRecordEntity.of(it) })
    }

    /** Existing records for [keys], chunked under SQLite's
     *  bound-variable limit. */
    suspend fun existing(
        keys: Collection<String>,
    ): Map<String, ArtRecords.Record> {
        val out = HashMap<String, ArtRecords.Record>()
        for (chunk in keys.chunked(400)) {
            dao.byKeys(chunk).forEach {
                out[it.identityKey] = it.toRecord()
            }
        }
        return out
    }

    suspend fun allKeys(): Set<String> = dao.allKeys().toHashSet()

    suspend fun count(): Int = dao.count()
}

/**
 * Shadow resolver queue: fills ArtRecords behind the existing
 * UI. Reuses the exact BackdropArt chain (addon meta by
 * canonical id -> exact-title search -> Cinemeta, Arabic raw +
 * transliterated) so identity rules cannot drift from the art
 * the UI paints today. Posters/scroll/playback win outright via
 * BackgroundWorkGate, the metered Data-saver gate is shared
 * with RatingPrefetch, concurrency 4 like the visible chain.
 */
object ArtRecordResolver {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(4)
    private var worker: Job? = null
    private var store: ArtRecordStore? = null

    @Volatile
    var lastCoverage: ArtRecords.Coverage? = null
        private set

    fun enqueue(
        context: Context,
        profileId: String,
        plan: ArtRecords.Plan,
    ) {
        val artStore = store ?: ArtRecordStore(context).also {
            store = it
        }
        // A new catalog publish supersedes the old queue; records
        // already written stay, the new plan re-checks existing.
        worker?.cancel()
        worker = scope.launch {
            runCatching { drain(artStore, profileId, plan) }
                .onFailure {
                    AppLog.w("ArtRecord") {
                        "shadow resolver stopped: " +
                            (it.message ?: it.javaClass.simpleName)
                    }
                }
        }
    }

    private suspend fun drain(
        artStore: ArtRecordStore,
        profileId: String,
        plan: ArtRecords.Plan,
    ) {
        val keys = plan.items.map {
            ArtRecords.identityKey(it, profileId)
        }
        val existing = artStore.existing(keys).toMutableMap()
        logCoverage(artStore, plan)
        val now = System.currentTimeMillis()
        val pending = plan.items.filter { item ->
            ArtRecords.needsResolve(
                existing[ArtRecords.identityKey(item, profileId)],
                now,
            )
        }
        var seeded = 0
        var found = 0
        var misses = 0
        var transient = 0
        // Chunked so a fling/playback starting mid-drain pauses
        // the next chunk instead of competing with posters.
        for (chunk in pending.chunked(12)) {
            while (!RatingPrefetch.gateOpen()) delay(5_000)
            BackgroundWorkGate.awaitIdle()
            val records = coroutineScope {
                chunk.map { item ->
                    async {
                        gate.withPermit {
                            resolveOne(item, profileId)
                        }
                    }
                }.awaitAll()
            }
            val toWrite = ArrayList<ArtRecords.Record>()
            for (record in records) {
                when {
                    record == null -> transient++
                    record.source == ArtRecords.SOURCE_CACHE -> {
                        seeded++
                        toWrite += record
                    }
                    record.source ==
                        ArtRecords.SOURCE_PROVIDER_MISS -> {
                        misses++
                        toWrite += record
                    }
                    else -> {
                        found++
                        toWrite += record
                    }
                }
            }
            artStore.upsert(toWrite)
        }
        val coverage = logCoverage(artStore, plan)
        AppLog.w("ArtRecord") {
            "shadow drain done seeded=$seeded found=$found " +
                "misses=$misses transient-unrecorded=$transient " +
                coverage.logLine()
        }
    }

    private fun resolveOne(
        item: StreamItem,
        profileId: String,
    ): ArtRecords.Record? {
        val now = System.currentTimeMillis()
        // Art the visible chain already proved needs no network.
        ArtRecords.cacheRecord(
            item, profileId, BackdropArt.artFor(item), now,
        )?.let { return it }
        val result = BackdropArt.resolveBlocking(item)
        return ArtRecords.recordFor(item, profileId, result, now)
    }

    private suspend fun logCoverage(
        artStore: ArtRecordStore,
        plan: ArtRecords.Plan,
    ): ArtRecords.Coverage {
        val coverage = ArtRecords.coverage(
            artStore.allKeys(), plan,
        )
        lastCoverage = coverage
        AppLog.w("ArtRecord") { coverage.logLine() }
        return coverage
    }
}

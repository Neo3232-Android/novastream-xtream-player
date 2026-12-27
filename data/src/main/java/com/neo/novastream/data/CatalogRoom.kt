package com.neo.novastream.data

import android.content.Context
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.AndroidSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString

/**
 * Room-backed catalog mirror (audit batch): one row per catalog
 * item so fallback load and ordered paging read LIMIT/OFFSET
 * pages instead of holding/decoding the whole ~60k catalog.
 * Audit J: the dead DAO search/category/count/PagingSource
 * queries and replaceCatalog (no caller; the UI pages via
 * OrderedCatalogPagingSource + itemsByIds) are removed, so
 * :data no longer needs the room3-paging artifact for the
 * PagingSourceDaoReturnTypeConverter (dropped from
 * data/build.gradle.kts + the version catalog, integration K).
 * Payload is the same stored form as the file cache: direct URLs,
 * catch-up templates and HTTP headers stay AES-GCM encrypted at
 * rest, never plain in SQLite. The file cache remains as the
 * rollback/fallback path; Room is written alongside it.
 *
 * v1.2.227 audit B (mirror cost vs read benefit): the mirror's
 * real reads are the fallback load (position order) and the
 * ordered paging page (itemId lookup). The category/name/
 * canonical indices served no live query — pure write cost on
 * every ~60k-row mirror rewrite — while the paging lookup had
 * NO itemId index and full-scanned per page. Indices now match
 * the real reads only. Schema v2 + destructive fallback: the
 * mirror is disposable and rebuilds from the file cache /
 * next refresh; user data never lives here.
 */
@Entity(
    tableName = "catalog_items",
    indices = [
        Index(
            value = ["profileHash", "type", "generation", "position"],
            unique = true,
        ),
        Index(value = ["profileHash", "type", "generation", "itemId"]),
    ],
)
data class CatalogItemEntity(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    val profileHash: String,
    val type: String,
    val position: Int,
    val itemId: String,
    val categoryId: String,
    val nameLower: String,
    val added: Long,
    val rating: Double,
    val canonicalId: String,
    val payloadJson: String,
    /** Audit2 #6: write generation; readers only see the
     *  generation meta points at, never a mixed save. */
    val generation: Long = 0L,
)

@Entity(tableName = "catalog_meta")
data class CatalogMetaEntity(
    @PrimaryKey val profileHash: String,
    val fetchedAt: Long,
    val liveCategoriesJson: String,
    val vodCategoriesJson: String,
    val seriesCategoriesJson: String,
    val accountJson: String,
    val epgUrlStored: String,
    val viaBackupServer: Boolean,
    val liveCount: Int,
    val vodCount: Int,
    val seriesCount: Int,
    val generation: Long = 0L,
    /** Content fingerprint (ids in order), Audit2 #6. */
    val fingerprint: String = "",
)

@Dao
interface CatalogDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItems(items: List<CatalogItemEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMeta(meta: CatalogMetaEntity)

    @Query("DELETE FROM catalog_items WHERE profileHash = :profileHash")
    suspend fun deleteItems(profileHash: String)

    @Query(
        "DELETE FROM catalog_items WHERE profileHash = :profileHash " +
            "AND generation != :generation",
    )
    suspend fun deleteOtherGenerations(
        profileHash: String,
        generation: Long,
    )

    @Query("DELETE FROM catalog_meta WHERE profileHash = :profileHash")
    suspend fun deleteMeta(profileHash: String)

    @Query("DELETE FROM catalog_items")
    suspend fun deleteAllItems()

    @Query("DELETE FROM catalog_meta")
    suspend fun deleteAllMeta()

    @Query("SELECT * FROM catalog_meta WHERE profileHash = :profileHash")
    suspend fun meta(profileHash: String): CatalogMetaEntity?

    @Query(
        "SELECT * FROM catalog_items WHERE profileHash = :profileHash AND type = :type " +
            "AND generation = (SELECT generation FROM catalog_meta " +
            "WHERE profileHash = :profileHash) " +
            "ORDER BY position ASC LIMIT :limit OFFSET :offset",
    )
    suspend fun page(
        profileHash: String,
        type: String,
        limit: Int,
        offset: Int,
    ): List<CatalogItemEntity>

    /**
     * One ordered page by item id (v1.2.212 Room Paging UI). The
     * caller supplies the exact browse/search order (dedupe,
     * versions, adult/hidden/taste, smart-search ranking and
     * external-rating sort cannot be expressed in SQL without
     * changing behaviour); Room supplies the page payloads.
     * Result order is unspecified: callers re-order by [itemIds].
     */
    @Query(
        "SELECT * FROM catalog_items WHERE profileHash = :profileHash AND type = :type " +
            "AND generation = (SELECT generation FROM catalog_meta " +
            "WHERE profileHash = :profileHash) " +
            "AND itemId IN (:itemIds)",
    )
    suspend fun itemsByIds(
        profileHash: String,
        type: String,
        itemIds: List<String>,
    ): List<CatalogItemEntity>
}

@Database(
    entities = [CatalogItemEntity::class, CatalogMetaEntity::class],
    version = 3,
    exportSchema = false,
)
abstract class CatalogDatabase : RoomDatabase() {
    abstract fun catalogDao(): CatalogDao
}

class CatalogRoomStore private constructor(context: Context) {

    companion object {
        // Audit2 #6: ONE process instance. Per-Store instances
        // each had their own writeMutex, serializing nothing.
        @Volatile private var instance: CatalogRoomStore? = null

        fun get(context: Context): CatalogRoomStore =
            instance ?: synchronized(this) {
                instance ?: CatalogRoomStore(
                    context.applicationContext,
                ).also { instance = it }
            }

        // Delete/clear tombstones: a detached mirror save that
        // STARTED before the delete must not resurrect it.
        private val tombstones =
            java.util.concurrent.ConcurrentHashMap<String, Long>()
        @Volatile private var clearTombstoneMs = 0L

        fun tombstoned(profileHash: String, startedAtMs: Long): Boolean =
            startedAtMs < clearTombstoneMs ||
                startedAtMs < (tombstones[profileHash] ?: 0L)

        /** Content fingerprint: section ids in order. Pure. */
        fun fingerprint(catalog: Catalog): String {
            val digest = java.security.MessageDigest
                .getInstance("SHA-256")
            fun add(type: String, items: List<StreamItem>) {
                digest.update(type.toByteArray(Charsets.UTF_8))
                items.forEachIndexed { index, item ->
                    digest.update(
                        "$index:${item.id};"
                            .toByteArray(Charsets.UTF_8),
                    )
                }
            }
            add("LIVE", catalog.live)
            add("VOD", catalog.vod)
            add("SERIES", catalog.series)
            return digest.digest().joinToString("") {
                "%02x".format(it)
            }
        }
    }

    private val db: CatalogDatabase by lazy {
        Room.databaseBuilder<CatalogDatabase>(
            context = context.applicationContext,
            name = context.applicationContext
                .getDatabasePath("streamora_catalog.db").absolutePath,
        )
            .setDriver(AndroidSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()
    }
    private val dao get() = db.catalogDao()

    // Serializes mirror writes: two refreshes racing chunk
    // inserts could otherwise interleave generations.
    private val writeMutex = kotlinx.coroutines.sync.Mutex()

    suspend fun save(
        profileHash: String,
        stored: Catalog,
        startedAtMs: Long = System.currentTimeMillis(),
    ) {
        writeMutex.lock()
        try {
            if (tombstoned(profileHash, startedAtMs)) return
            saveLocked(profileHash, stored)
        } finally {
            writeMutex.unlock()
        }
    }

    private suspend fun saveLocked(profileHash: String, stored: Catalog) {
        // Unchanged generation already mirrored: rewriting
        // ~60k rows + indices is pure cost (duplicate saves
        // happen when the file cache is re-committed).
        val existing = dao.meta(profileHash)
        val print = fingerprint(stored)
        if (existing != null &&
            existing.fetchedAt == stored.fetchedAt &&
            existing.fingerprint == print &&
            existing.liveCount == stored.live.size &&
            existing.vodCount == stored.vod.size &&
            existing.seriesCount == stored.series.size
        ) return
        // Audit2 #6: write the NEW generation beside the old,
        // flip meta to it last, then drop old rows. A crash
        // mid-save leaves the previous generation readable;
        // readers never mix generations.
        val generation = (existing?.generation ?: 0L) + 1L
        // Stream chunks: encoding all ~60k entities + payload
        // strings into one list first doubled the memory peak
        // of every mirror write.
        val chunk = ArrayList<CatalogItemEntity>(500)
        suspend fun flush() {
            if (chunk.isNotEmpty()) {
                dao.insertItems(chunk.toList())
                chunk.clear()
            }
        }
        suspend fun addAll(type: ContentType, items: List<StreamItem>) {
            items.forEachIndexed { index, item ->
                chunk += CatalogItemEntity(
                    profileHash = profileHash,
                    type = type.name,
                    position = index,
                    itemId = item.id,
                    categoryId = item.categoryId,
                    nameLower = item.name.lowercase(),
                    added = item.added,
                    rating = item.rating,
                    canonicalId = item.canonicalId,
                    payloadJson = JsonUtil.json.encodeToString(item),
                    generation = generation,
                )
                if (chunk.size >= 500) flush()
            }
        }
        addAll(ContentType.LIVE, stored.live)
        addAll(ContentType.VOD, stored.vod)
        addAll(ContentType.SERIES, stored.series)
        flush()
        val meta = CatalogMetaEntity(
            profileHash = profileHash,
            fetchedAt = stored.fetchedAt,
            liveCategoriesJson = JsonUtil.json.encodeToString(
                ListSerializer(Category.serializer()), stored.liveCategories,
            ),
            vodCategoriesJson = JsonUtil.json.encodeToString(
                ListSerializer(Category.serializer()), stored.vodCategories,
            ),
            seriesCategoriesJson = JsonUtil.json.encodeToString(
                ListSerializer(Category.serializer()), stored.seriesCategories,
            ),
            accountJson = stored.account?.let {
                JsonUtil.json.encodeToString(it)
            } ?: "",
            epgUrlStored = stored.epgUrl,
            viaBackupServer = stored.viaBackupServer,
            liveCount = stored.live.size,
            vodCount = stored.vod.size,
            seriesCount = stored.series.size,
            generation = generation,
            fingerprint = print,
        )
        dao.insertMeta(meta)
        dao.deleteOtherGenerations(profileHash, generation)
    }

    /** Reconstruct the stored-form catalog, paging rows in blocks. */
    suspend fun load(profileHash: String): Catalog? {
        val meta = dao.meta(profileHash) ?: return null
        suspend fun items(type: ContentType, total: Int): List<StreamItem> {
            val out = ArrayList<StreamItem>(total)
            var offset = 0
            while (offset < total) {
                val rows = dao.page(profileHash, type.name, 1000, offset)
                if (rows.isEmpty()) break
                rows.mapTo(out) {
                    JsonUtil.json.decodeFromString<StreamItem>(it.payloadJson)
                }
                offset += rows.size
            }
            return if (out.size == total) out else emptyList()
        }
        val live = items(ContentType.LIVE, meta.liveCount)
        val vod = items(ContentType.VOD, meta.vodCount)
        val series = items(ContentType.SERIES, meta.seriesCount)
        if (live.size != meta.liveCount || vod.size != meta.vodCount ||
            series.size != meta.seriesCount
        ) return null
        fun categories(json: String): List<Category> =
            JsonUtil.json.decodeFromString(
                ListSerializer(Category.serializer()), json,
            )
        return Catalog(
            liveCategories = categories(meta.liveCategoriesJson),
            vodCategories = categories(meta.vodCategoriesJson),
            seriesCategories = categories(meta.seriesCategoriesJson),
            live = live,
            vod = vod,
            series = series,
            account = meta.accountJson.takeIf { it.isNotBlank() }?.let {
                JsonUtil.json.decodeFromString<AccountInfo>(it)
            },
            fetchedAt = meta.fetchedAt,
            epgUrl = meta.epgUrlStored,
            viaBackupServer = meta.viaBackupServer,
        )
    }

    suspend fun page(
        profileHash: String,
        type: ContentType,
        limit: Int,
        offset: Int,
    ): List<StreamItem> = dao.page(profileHash, type.name, limit, offset)
        .map { JsonUtil.json.decodeFromString<StreamItem>(it.payloadJson) }

    suspend fun meta(profileHash: String): CatalogMetaEntity? =
        dao.meta(profileHash)

    /**
     * Stored-form items for [itemIds], re-ordered to match it
     * exactly. Returns fewer items than requested when Room is
     * missing rows (stale/partial mirror); the paging source
     * treats any mismatch as an error so the UI falls back to
     * the in-memory list instead of showing a shifted grid.
     */
    suspend fun itemsByIds(
        profileHash: String,
        type: ContentType,
        itemIds: List<String>,
    ): List<StreamItem> {
        if (itemIds.isEmpty()) return emptyList()
        // Chunked IN lists: a deep-scroll page request must
        // never exceed SQLite's bound-variable limit.
        val rows = ArrayList<CatalogItemEntity>(itemIds.size)
        for (chunk in itemIds.chunked(400)) {
            rows += dao.itemsByIds(profileHash, type.name, chunk)
        }
        if (rows.size != itemIds.size) return emptyList()
        val byId = rows.associateBy { it.itemId }
        if (byId.size != itemIds.size) return emptyList()
        return itemIds.map { id ->
            val row = byId[id] ?: return emptyList()
            JsonUtil.json.decodeFromString<StreamItem>(row.payloadJson)
        }
    }

    suspend fun delete(profileHash: String) {
        tombstones[profileHash] = System.currentTimeMillis()
        writeMutex.lock()
        try {
            dao.deleteMeta(profileHash)
            dao.deleteItems(profileHash)
        } finally {
            writeMutex.unlock()
        }
    }

    suspend fun clear() {
        clearTombstoneMs = System.currentTimeMillis()
        writeMutex.lock()
        try {
            dao.deleteAllMeta()
            dao.deleteAllItems()
        } finally {
            writeMutex.unlock()
        }
    }
}

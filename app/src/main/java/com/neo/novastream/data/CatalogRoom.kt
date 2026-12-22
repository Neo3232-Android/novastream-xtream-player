package com.neo.novastream.data

import android.content.Context
import androidx.paging.PagingSource
import androidx.room3.Dao
import androidx.room3.DaoReturnTypeConverters
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.Transaction
import androidx.room3.paging.PagingSourceDaoReturnTypeConverter
import androidx.sqlite.driver.AndroidSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString

/**
 * Room-backed catalog paging (audit batch): one row per catalog
 * item so browse/search can page with LIMIT/OFFSET (and Paging 3)
 * instead of holding/decoding the whole ~60k catalog for a page.
 * Payload is the same stored form as the file cache: direct URLs,
 * catch-up templates and HTTP headers stay AES-GCM encrypted at
 * rest, never plain in SQLite. The file cache remains as the
 * rollback/fallback path; Room is written alongside it.
 */
@Entity(
    tableName = "catalog_items",
    indices = [
        Index(value = ["profileHash", "type", "position"], unique = true),
        Index(value = ["profileHash", "type", "categoryId", "added"]),
        Index(value = ["profileHash", "type", "nameLower"]),
        Index(value = ["profileHash", "canonicalId"]),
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
)

@Dao
@DaoReturnTypeConverters(PagingSourceDaoReturnTypeConverter::class)
interface CatalogDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItems(items: List<CatalogItemEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMeta(meta: CatalogMetaEntity)

    @Query("DELETE FROM catalog_items WHERE profileHash = :profileHash")
    suspend fun deleteItems(profileHash: String)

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
            "ORDER BY position ASC LIMIT :limit OFFSET :offset",
    )
    suspend fun page(
        profileHash: String,
        type: String,
        limit: Int,
        offset: Int,
    ): List<CatalogItemEntity>

    @Query(
        "SELECT * FROM catalog_items WHERE profileHash = :profileHash AND type = :type " +
            "AND categoryId = :categoryId ORDER BY added DESC, position ASC " +
            "LIMIT :limit OFFSET :offset",
    )
    suspend fun pageCategoryRecent(
        profileHash: String,
        type: String,
        categoryId: String,
        limit: Int,
        offset: Int,
    ): List<CatalogItemEntity>

    @Query(
        "SELECT * FROM catalog_items WHERE profileHash = :profileHash AND type = :type " +
            "AND nameLower LIKE '%' || :queryLower || '%' " +
            "ORDER BY position ASC LIMIT :limit OFFSET :offset",
    )
    suspend fun searchPage(
        profileHash: String,
        type: String,
        queryLower: String,
        limit: Int,
        offset: Int,
    ): List<CatalogItemEntity>

    @Query(
        "SELECT COUNT(*) FROM catalog_items WHERE profileHash = :profileHash AND type = :type",
    )
    suspend fun count(profileHash: String, type: String): Int

    @Query(
        "SELECT * FROM catalog_items WHERE profileHash = :profileHash AND type = :type " +
            "ORDER BY position ASC",
    )
    fun pagingSource(profileHash: String, type: String): PagingSource<Int, CatalogItemEntity>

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
            "AND itemId IN (:itemIds)",
    )
    suspend fun itemsByIds(
        profileHash: String,
        type: String,
        itemIds: List<String>,
    ): List<CatalogItemEntity>

    @Transaction
    suspend fun replaceCatalog(
        profileHash: String,
        meta: CatalogMetaEntity,
        chunks: List<List<CatalogItemEntity>>,
    ) {
        deleteItems(profileHash)
        deleteMeta(profileHash)
        for (chunk in chunks) insertItems(chunk)
        insertMeta(meta)
    }
}

@Database(
    entities = [CatalogItemEntity::class, CatalogMetaEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class CatalogDatabase : RoomDatabase() {
    abstract fun catalogDao(): CatalogDao
}

class CatalogRoomStore(context: Context) {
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

    suspend fun save(profileHash: String, stored: Catalog) {
        val entities = ArrayList<CatalogItemEntity>(
            stored.live.size + stored.vod.size + stored.series.size,
        )
        fun addAll(type: ContentType, items: List<StreamItem>) {
            items.forEachIndexed { index, item ->
                entities += CatalogItemEntity(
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
                )
            }
        }
        addAll(ContentType.LIVE, stored.live)
        addAll(ContentType.VOD, stored.vod)
        addAll(ContentType.SERIES, stored.series)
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
        )
        dao.replaceCatalog(profileHash, meta, entities.chunked(500))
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

    fun pagingSource(
        profileHash: String,
        type: ContentType,
    ): PagingSource<Int, CatalogItemEntity> =
        dao.pagingSource(profileHash, type.name)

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
        val rows = dao.itemsByIds(profileHash, type.name, itemIds)
        if (rows.size != itemIds.size) return emptyList()
        val byId = rows.associateBy { it.itemId }
        if (byId.size != itemIds.size) return emptyList()
        return itemIds.map { id ->
            val row = byId[id] ?: return emptyList()
            JsonUtil.json.decodeFromString<StreamItem>(row.payloadJson)
        }
    }

    suspend fun delete(profileHash: String) {
        dao.deleteItems(profileHash)
        dao.deleteMeta(profileHash)
    }

    suspend fun clear() {
        dao.deleteAllItems()
        dao.deleteAllMeta()
    }
}

package com.neo.novastream.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Row-per-entry SQLite store for disposable string-map caches
 * (structural phase: SQLite caches).
 *
 * Ratings / cast / series-detail / backdrop / franchise / trailer /
 * logo / skip / person-photo caches used to be one JSON blob per
 * cache in the cache DataStore: every save re-encoded and rewrote
 * the whole map (ratings alone can hold 20k entries), and every
 * read decoded it whole. They now live as rows keyed by
 * (cache_name, entry_key); a save writes only the diff
 * ([CacheDbLogic.planReplace]), so persisting a handful of new
 * ratings touches a handful of rows.
 *
 * Disposable by design: corruption or a failed open degrades to an
 * empty cache and everything refetches. User data NEVER lives here
 * (pinned by unit test). Rollback to v1.2.150 simply refetches
 * these caches from the network; profiles/lists/settings and the
 * catalog files are untouched.
 *
 * Insertion order is preserved with an explicit [seq] column
 * because the byte/count trim drops eldest entries first — the
 * map order the ViewModel hands us IS the eviction order.
 */
class CacheDb(context: Context) :
    SQLiteOpenHelper(context, "disposable_cache.db", null, 1) {

    // Last known rows per cache in this process. replaceAll used
    // to re-read every row (ratings: up to 20k) from SQLite just
    // to plan a handful of diff writes; a debounced persist could
    // land during playback and compete for CPU/IO. This process
    // is the only writer, so the cached rows stay exact; any
    // failure invalidates them and the next save re-reads.
    private val rowsLock = Any()
    private val lastRows = HashMap<String, List<CacheDbLogic.Row>>()

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        runCatching { db.enableWriteAheadLogging() }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE cache_entries(" +
                "cache_name TEXT NOT NULL, entry_key TEXT NOT NULL," +
                " value TEXT NOT NULL, seq INTEGER NOT NULL," +
                " PRIMARY KEY(cache_name, entry_key))",
        )
        db.execSQL(
            "CREATE INDEX idx_cache_seq" +
                " ON cache_entries(cache_name, seq)",
        )
        // Distinguishes "migrated and legitimately empty" from
        // "not migrated yet" so a cleared cache is never
        // re-imported from the frozen legacy blob on relaunch.
        db.execSQL(
            "CREATE TABLE cache_meta(" +
                "cache_name TEXT PRIMARY KEY, migrated_at INTEGER)",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        // Disposable entries: drop and recreate; everything
        // refetches. Audit2 #35: cache_meta is KEPT — dropping it
        // made a cleared cache look unmigrated and resurrected
        // the frozen legacy DataStore blob on next launch.
        db.execSQL("DROP TABLE IF EXISTS cache_entries")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS cache_meta(" +
                "cache_name TEXT PRIMARY KEY, migrated_at INTEGER)",
        )
        db.execSQL(
            "CREATE TABLE cache_entries(" +
                "cache_name TEXT NOT NULL, entry_key TEXT NOT NULL," +
                " value TEXT NOT NULL, seq INTEGER NOT NULL," +
                " PRIMARY KEY(cache_name, entry_key))",
        )
        db.execSQL(
            "CREATE INDEX idx_cache_seq" +
                " ON cache_entries(cache_name, seq)",
        )
        synchronized(rowsLock) { lastRows.clear() }
    }

    fun isMigrated(cacheName: String): Boolean = runCatching {
        readableDatabase.query(
            "cache_meta", arrayOf("cache_name"),
            "cache_name=?", arrayOf(cacheName),
            null, null, null, "1",
        ).use { it.moveToFirst() }
    }.getOrDefault(false)

    fun markMigrated(cacheName: String) {
        runCatching {
            val values = ContentValues().apply {
                put("cache_name", cacheName)
                put("migrated_at", System.currentTimeMillis())
            }
            writableDatabase.insertWithOnConflict(
                "cache_meta", null, values,
                SQLiteDatabase.CONFLICT_IGNORE,
            )
        }
    }

    /** All rows for [cacheName] in insertion (eviction) order. */
    fun readAll(cacheName: String): LinkedHashMap<String, String> =
        synchronized(rowsLock) {
            // Audit2 #35: serve the exact in-process row cache
            // instead of holding the lock across a full SQLite
            // read (20k rating rows) on every flow emission.
            // This process is the only writer and every write
            // path maintains lastRows; failures invalidate it.
            val rows = lastRows[cacheName] ?: readRows(cacheName)
                .also { lastRows[cacheName] = it }
            LinkedHashMap(rows.associate { it.key to it.value })
        }

    private fun readRows(cacheName: String): List<CacheDbLogic.Row> {
        val out = ArrayList<CacheDbLogic.Row>()
        runCatching {
            readableDatabase.query(
                "cache_entries", arrayOf("entry_key", "value", "seq"),
                "cache_name=?", arrayOf(cacheName),
                null, null, "seq ASC",
            ).use { c ->
                while (c.moveToNext()) {
                    out.add(
                        CacheDbLogic.Row(
                            c.getString(0), c.getString(1), c.getLong(2),
                        ),
                    )
                }
            }
        }
        return out
    }

    fun isEmpty(cacheName: String): Boolean = runCatching {
        readableDatabase.query(
            "cache_entries", arrayOf("entry_key"),
            "cache_name=?", arrayOf(cacheName),
            null, null, null, "1",
        ).use { !it.moveToFirst() }
    }.getOrDefault(true)

    /**
     * Replace [cacheName] with [entries] (already trimmed by the
     * caller), writing only changed/removed rows in one
     * transaction. Returns false on any failure; the caller keeps
     * serving the in-memory map and the next save retries.
     */
    fun replaceAll(
        cacheName: String,
        entries: Map<String, String>,
    ): Boolean = synchronized(rowsLock) {
        runCatching {
            val db = writableDatabase
            val oldRows = lastRows[cacheName] ?: readRows(cacheName)
            val plan = CacheDbLogic.planReplace(oldRows, entries)
            db.beginTransaction()
            try {
                for (key in plan.deletes) {
                    db.delete(
                        "cache_entries",
                        "cache_name=? AND entry_key=?",
                        arrayOf(cacheName, key),
                    )
                }
                for ((key, value, seq) in plan.upserts) {
                    val values = ContentValues().apply {
                        put("cache_name", cacheName)
                        put("entry_key", key)
                        put("value", value)
                        put("seq", seq)
                    }
                    db.insertWithOnConflict(
                        "cache_entries", null, values,
                        SQLiteDatabase.CONFLICT_REPLACE,
                    )
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            val updated = LinkedHashMap<String, CacheDbLogic.Row>()
            for (row in oldRows) updated[row.key] = row
            for (key in plan.deletes) updated.remove(key)
            for ((key, value, seq) in plan.upserts) {
                updated[key] = CacheDbLogic.Row(key, value, seq)
            }
            lastRows[cacheName] = updated.values.toList()
            true
        }.getOrElse {
            lastRows.remove(cacheName)
            false
        }
    }

    fun clear(cacheName: String) {
        // Audit2 #35: delete under the same lock as replaceAll,
        // so a concurrent save cannot resurrect cleared rows
        // (or clear rows a save just wrote).
        synchronized(rowsLock) {
            lastRows[cacheName] = emptyList()
            runCatching {
                writableDatabase.delete(
                    "cache_entries", "cache_name=?",
                    arrayOf(cacheName),
                )
            }.onFailure {
                lastRows.remove(cacheName)
                AppLog.w("cache-db") { "clear failed: $cacheName" }
            }
        }
    }

    companion object {
        @Volatile
        private var instance: CacheDb? = null

        /** One helper per process; Store instances are built freely. */
        fun get(context: Context): CacheDb =
            instance ?: synchronized(this) {
                instance ?: CacheDb(context.applicationContext)
                    .also { instance = it }
            }
    }
}

/** Pure diff logic, unit-tested without Android SQLite. */
object CacheDbLogic {

    data class Upsert(val key: String, val value: String, val seq: Long)

    data class Plan(
        val upserts: List<Upsert>,
        val deletes: List<String>,
    )

    data class Row(val key: String, val value: String, val seq: Long)

    /**
     * Diff [old] -> [new]: upsert only new/changed rows, delete
     * removed keys. Existing keys keep their seq (first-seen
     * eviction order): caller maps are insertion-ordered, updates
     * to an existing key keep its position, new keys append, and
     * the trim drops eldest — so relative order of survivors never
     * changes and a save that adds five ratings writes five rows,
     * not twenty thousand. Brand-new keys get seq above the old
     * maximum, in [new] order.
     */
    fun planReplace(old: List<Row>, new: Map<String, String>): Plan {
        val oldByKey = old.associateBy { it.key }
        var nextSeq = (old.maxOfOrNull { it.seq } ?: -1L) + 1L
        val upserts = ArrayList<Upsert>()
        for ((key, value) in new) {
            val existing = oldByKey[key]
            when {
                existing == null ->
                    upserts.add(Upsert(key, value, nextSeq++))
                existing.value != value ->
                    upserts.add(Upsert(key, value, existing.seq))
            }
        }
        val deletes = old.map { it.key }.filter { it !in new }
        return Plan(upserts, deletes)
    }
}

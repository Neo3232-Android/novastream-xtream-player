package com.neo.novastream.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlin.coroutines.coroutineContext

/**
 * SQLite cast index (v1.2.60): canonical person key -> title IDs.
 *
 * Replaces the in-memory people index (a ~48k-title map held in RAM
 * and rebuilt every launch). Built once per catalog version, off the
 * main thread, in small chunks with yields/pauses between them so it
 * never competes with scrolling; actor lookup is an indexed query.
 * Arabic/Latin aliases of one person share the canonical key
 * (CatalogQuery.personKey folds كريم عبد العزيز and Karim Abdel Aziz
 * together); token-order and consonant-skeleton aliases are stored
 * too, with a bounded fuzzy scan over distinct keys as last resort.
 * No TMDB person ID exists in the catalog model, so the canonical
 * key is the identity. Any failure degrades to the old lookup path.
 */
class CastIndexDb(context: Context) :
    // v2 (audit v1.2.83): titles carry is_adult so person search can
    // exclude adult-only people while parental control is locked.
    // onUpgrade drops everything; meta goes too, so the index simply
    // rebuilds for the current catalog and lookups fall back until then.
    // v3: wider cast/director indexing + Arabic p/v skeleton aliases.
    SQLiteOpenHelper(context, "cast_index.db", null, 3) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE people(profile_id TEXT, person_key TEXT," +
                " display_name TEXT, PRIMARY KEY(profile_id, person_key))"
        )
        db.execSQL(
            "CREATE TABLE aliases(profile_id TEXT, alias_key TEXT," +
                " person_key TEXT, PRIMARY KEY(profile_id, alias_key, person_key))"
        )
        db.execSQL(
            "CREATE TABLE titles(profile_id TEXT, person_key TEXT," +
                " item_type TEXT, item_id TEXT, is_adult INTEGER DEFAULT 0," +
                " PRIMARY KEY(profile_id, person_key, item_type, item_id))"
        )
        db.execSQL(
            "CREATE TABLE meta(profile_id TEXT PRIMARY KEY, catalog_fetched_at INTEGER)"
        )
        db.execSQL("CREATE INDEX idx_aliases ON aliases(profile_id, alias_key)")
        db.execSQL("CREATE INDEX idx_titles ON titles(profile_id, person_key)")
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        db.execSQL("DROP TABLE IF EXISTS people")
        db.execSQL("DROP TABLE IF EXISTS aliases")
        db.execSQL("DROP TABLE IF EXISTS titles")
        db.execSQL("DROP TABLE IF EXISTS meta")
        onCreate(db)
    }

    /** Remove every row for a deleted profile (orphan cleanup). */
    fun deleteProfile(profileId: String) {
        runCatching {
            val db = writableDatabase
            db.beginTransaction()
            try {
                for (table in listOf("people", "aliases", "titles", "meta")) {
                    db.delete(table, "profile_id=?", arrayOf(profileId))
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    fun isBuiltFor(profileId: String, catalogFetchedAt: Long): Boolean =
        runCatching {
            readableDatabase.query(
                "meta", arrayOf("catalog_fetched_at"), "profile_id=?",
                arrayOf(profileId), null, null, null,
            ).use { c -> c.moveToFirst() && c.getLong(0) == catalogFetchedAt }
        }.getOrDefault(false)

    /**
     * Chunked build: 1,500 titles per transaction, yield + short pause
     * between chunks. Meta is written last, so a cancelled/partial
     * build is never queried (caller falls back until it completes).
     */
    suspend fun build(profileId: String, catalog: Catalog) {
        withContext(Dispatchers.IO) {
            val db = writableDatabase
            db.beginTransaction()
            try {
                for (table in listOf("people", "aliases", "titles", "meta")) {
                    db.delete(table, "profile_id=?", arrayOf(profileId))
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            val items = catalog.vod + catalog.series
            var i = 0
            while (i < items.size) {
                coroutineContext.ensureActive()
                val end = minOf(i + 1_500, items.size)
                db.beginTransaction()
                try {
                    while (i < end) {
                        val item = items[i++]
                        val castNames = LinkedHashSet<String>()
                        for (m in item.castMembers) castNames.add(m.name)
                        castNames.addAll(CatalogQuery.parseCastNames(item.cast))
                        val directorNames =
                            CatalogQuery.parseCastNames(item.director)
                        val names = castNames.take(12) +
                            directorNames.filter { it !in castNames }.take(4)
                        for (name in names) {
                            val key = CatalogQuery.personKey(name)
                            if (key.isBlank()) continue
                            db.insertWithOnConflict(
                                "people", null, ContentValues().apply {
                                    put("profile_id", profileId)
                                    put("person_key", key)
                                    put(
                                        "display_name",
                                        CatalogQuery.canonicalPersonName(name),
                                    )
                                }, SQLiteDatabase.CONFLICT_IGNORE,
                            )
                            for (alias in setOf(
                                key,
                                CatalogQuery.personTokenKey(name),
                                CatalogQuery.personSkeleton(name),
                            )) {
                                if (alias.isBlank()) continue
                                db.insertWithOnConflict(
                                    "aliases", null, ContentValues().apply {
                                        put("profile_id", profileId)
                                        put("alias_key", alias)
                                        put("person_key", key)
                                    }, SQLiteDatabase.CONFLICT_IGNORE,
                                )
                            }
                            db.insertWithOnConflict(
                                "titles", null, ContentValues().apply {
                                    put("profile_id", profileId)
                                    put("person_key", key)
                                    put("item_type", item.type.name)
                                    put("item_id", item.id)
                                    // Catalog items are adult-marked at
                                    // publish (adult category / flag).
                                    put("is_adult", if (AdultFilter.isAdult(item)) 1 else 0)
                                }, SQLiteDatabase.CONFLICT_IGNORE,
                            )
                        }
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
                yield()
                delay(12)
            }
            db.insertWithOnConflict(
                "meta", null, ContentValues().apply {
                    put("profile_id", profileId)
                    put("catalog_fetched_at", catalog.fetchedAt)
                }, SQLiteDatabase.CONFLICT_REPLACE,
            )
        }
    }

    /**
     * Bounded person-search candidates for [query]: people whose
     * canonical key contains the query's first token (indexed table,
     * candidate cap, title counts attached). Ranking/typo tolerance
     * is CatalogQuery.rankPeople on this small pool — never a scan
     * of the catalog or of every person on each keystroke. Empty
     * when the index is not built for this catalog yet.
     */
    fun searchPeople(
        profileId: String,
        catalogFetchedAt: Long,
        query: String,
        limit: Int = 1000,
        hideAdult: Boolean = false,
    ): List<CatalogQuery.PersonHit> {
        if (!isBuiltFor(profileId, catalogFetchedAt)) return emptyList()
        val key = CatalogQuery.personKey(query)
        val tokens = key.split(' ').filter { it.length >= 2 }
        if (tokens.isEmpty()) return emptyList()
        fun pattern(value: String) =
            "%" + value.replace("%", "").replace("_", "") + "%"
        // Every token + skeleton alias is a candidate route. The old
        // first-token-only pool, capped by title count, could crowd
        // out the exact actor/director before ranking ever saw them.
        val routes = LinkedHashSet<String>()
        routes.add(key)
        routes.add(CatalogQuery.personTokenKey(query))
        routes.add(CatalogQuery.personSkeleton(query))
        val clauses = ArrayList<String>()
        val args = ArrayList<String>()
        args.add(profileId)
        for (route in routes.filter { it.isNotBlank() }) {
            clauses.add(
                "p.person_key IN (SELECT person_key FROM aliases " +
                    "WHERE profile_id = ? AND alias_key = ?)"
            )
            args.add(profileId); args.add(route)
        }
        for (token in tokens) {
            clauses.add("p.person_key LIKE ?")
            args.add(pattern(token))
        }
        for (token in CatalogQuery.personSkeleton(query)
            .split(' ').filter { it.length >= 2 }) {
            clauses.add(
                "p.person_key IN (SELECT person_key FROM aliases " +
                    "WHERE profile_id = ? AND alias_key LIKE ?)"
            )
            args.add(profileId); args.add(pattern(token))
        }
        val adultClause = if (hideAdult) "AND t.is_adult = 0 " else ""
        val havingClause = if (hideAdult) "HAVING COUNT(t.item_id) > 0 " else ""
        args.add(key); args.add(limit.toString())
        return runCatching {
            readableDatabase.rawQuery(
                "SELECT p.display_name, COUNT(t.item_id) FROM people p " +
                    "LEFT JOIN titles t ON t.profile_id = p.profile_id " +
                    "AND t.person_key = p.person_key " + adultClause +
                    "WHERE p.profile_id = ? AND (" +
                    clauses.joinToString(" OR ") + ") " +
                    "GROUP BY p.person_key " + havingClause +
                    "ORDER BY CASE WHEN p.person_key = ? THEN 0 ELSE 1 END, " +
                    "COUNT(t.item_id) DESC LIMIT ?",
                args.toTypedArray(),
            ).use { c ->
                val out = ArrayList<CatalogQuery.PersonHit>()
                while (c.moveToNext()) {
                    out.add(
                        CatalogQuery.PersonHit(
                            name = c.getString(0).orEmpty(),
                            titleCount = c.getInt(1),
                        )
                    )
                }
                out
            }
        }.getOrDefault(emptyList())
    }

    /** Title keys ("TYPE_id") for a person, exact/alias/skeleton/fuzzy. */
    fun titleKeysFor(
        profileId: String,
        personName: String,
        hideAdult: Boolean = false,
    ): List<String> =
        runCatching {
            val db = readableDatabase
            val personKeys = LinkedHashSet<String>()
            for (alias in listOf(
                CatalogQuery.personKey(personName),
                CatalogQuery.personTokenKey(personName),
                CatalogQuery.personSkeleton(personName),
            )) {
                if (alias.isBlank() || personKeys.isNotEmpty()) continue
                db.query(
                    "aliases", arrayOf("person_key"),
                    "profile_id=? AND alias_key=?",
                    arrayOf(profileId, alias), null, null, null,
                ).use { c -> while (c.moveToNext()) personKeys.add(c.getString(0)) }
            }
            if (personKeys.isEmpty()) {
                // Bounded fuzzy fallback over distinct people (actor tap
                // only, off-main), never a catalog rescan.
                db.query(
                    "people", arrayOf("person_key"), "profile_id=?",
                    arrayOf(profileId), null, null, null,
                ).use { c ->
                    while (c.moveToNext() && personKeys.size < 20) {
                        val candidate = c.getString(0)
                        if (CatalogQuery.personMatches(personName, candidate)) {
                            personKeys.add(candidate)
                        }
                    }
                }
            }
            val out = LinkedHashSet<String>()
            for (key in personKeys) {
                db.query(
                    "titles", arrayOf("item_type", "item_id"),
                    if (hideAdult) {
                        "profile_id=? AND person_key=? AND is_adult=0"
                    } else {
                        "profile_id=? AND person_key=?"
                    },
                    arrayOf(profileId, key), null, null, null,
                ).use { c ->
                    while (c.moveToNext()) out.add("${c.getString(0)}_${c.getString(1)}")
                }
            }
            out.toList()
        }.getOrDefault(emptyList())
}

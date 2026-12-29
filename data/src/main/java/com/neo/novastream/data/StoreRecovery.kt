package com.neo.novastream.data

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * DataStore corruption backup + schema recovery.
 *
 * A rolling copy of the raw preferences (stored forms only, so
 * passwords/credential URLs stay encrypted) is kept in app-private
 * storage. If the DataStore file corrupts, the corruption handler
 * restores from this backup instead of wiping everything. On top
 * of that, list/settings decoding salvages what it can: one bad
 * entry or field no longer discards the whole value.
 */
object DataStoreBackup {
    /** Set by Store init before any DataStore collection starts. */
    @Volatile
    var dir: File? = null

    private const val FILE_NAME = "datastore_backup.json"

    private fun file(): File? = dir?.let { File(it, FILE_NAME) }

    // Disposable caches excluded from the corruption backup
    // (v1.2.136): re-encoding ratings/cast/series caches (MBs of
    // JSON) 2s after every save burst was global scroll churn.
    // User data (profiles/settings/favorites/history/…) is what
    // the backup exists to protect; caches refetch.
    private val cacheKeys = setOf(
        "cast_index", "person_photos_v4", "filmography_v1",
        "trailer_cache_v1", "channel_logos_v1", "imdb_ratings_v2",
        "tmdb_ratings_v3", "skip_segments_v1", "tmdb_cast_v3",
        "backdrop_art_v1", "home_snapshot_v1",
        "catalog_section_bytes_v1", "series_detail_cache_v1",
        "franchise_members_v1",
    )

    fun userKeyCount(prefs: Preferences): Int =
        prefs.asMap().keys.count { it.name !in cacheKeys }

    /** Serialize raw preferences to a small typed JSON envelope. */
    fun encode(prefs: Preferences): String {
        val root = buildJsonObject {
            for ((key, value) in prefs.asMap()) {
                if (key.name in cacheKeys) continue
                put(key.name, buildJsonObject {
                    when (value) {
                        is String -> { put("t", "s"); put("v", value) }
                        is Int -> { put("t", "i"); put("v", value) }
                        is Long -> { put("t", "l"); put("v", value) }
                        is Float -> { put("t", "f"); put("v", value) }
                        is Double -> { put("t", "d"); put("v", value) }
                        is Boolean -> { put("t", "b"); put("v", value) }
                        is Set<*> -> {
                            put("t", "ss")
                            put(
                                "v",
                                kotlinx.serialization.json.JsonArray(
                                    value.filterIsInstance<String>()
                                        .map { JsonPrimitive(it) },
                                ),
                            )
                        }
                        else -> { put("t", "s"); put("v", value.toString()) }
                    }
                })
            }
        }
        return root.toString()
    }

    fun decode(json: String): Preferences {
        val root = runCatching {
            Json.parseToJsonElement(json) as? JsonObject
        }.getOrNull() ?: return mutablePreferencesOf()
        val prefs = mutablePreferencesOf()
        for ((name, element) in root) {
            val obj = element as? JsonObject ?: continue
            val type = (obj["t"] as? JsonPrimitive)?.content ?: continue
            val value = obj["v"] ?: continue
            runCatching {
                when (type) {
                    "s" -> (value as? JsonPrimitive)?.content?.let {
                        prefs[stringPreferencesKey(name)] = it
                    }
                    "i" -> (value as? JsonPrimitive)?.intOrNull?.let {
                        prefs[intPreferencesKey(name)] = it
                    }
                    "l" -> (value as? JsonPrimitive)?.longOrNull?.let {
                        prefs[longPreferencesKey(name)] = it
                    }
                    "f" -> (value as? JsonPrimitive)?.floatOrNull?.let {
                        prefs[floatPreferencesKey(name)] = it
                    }
                    "d" -> (value as? JsonPrimitive)?.doubleOrNull?.let {
                        prefs[doublePreferencesKey(name)] = it
                    }
                    "b" -> (value as? JsonPrimitive)?.booleanOrNull?.let {
                        prefs[booleanPreferencesKey(name)] = it
                    }
                    "ss" -> (value as? JsonArray)?.let { arr ->
                        prefs[stringSetPreferencesKey(name)] = arr
                            .filterIsInstance<JsonPrimitive>()
                            .map { it.content }.toSet()
                    }
                }
            }
        }
        return prefs
    }

    /**
     * Refuse to overwrite a good backup with an empty or drastically
     * smaller snapshot (the signature of a wiped/corrupt read).
     */
    fun shouldWriteBackup(
        previousKeyCount: Int,
        newKeyCount: Int,
        previousJson: String?,
        newJson: String,
    ): Boolean {
        if (newKeyCount == 0) return false
        if (previousJson == newJson) return false
        if (previousKeyCount >= 4 && newKeyCount * 2 < previousKeyCount) {
            return false
        }
        // Audit2 #42: same key count but drastically smaller
        // payload = emptied lists overwriting a good backup.
        // A stale-but-complete backup beats a fresh empty one;
        // legitimate mass deletion simply keeps the older copy.
        if (previousJson != null && previousJson.length > 4096 &&
            newJson.length * 2 < previousJson.length
        ) {
            return false
        }
        return true
    }

    @Synchronized
    fun write(prefs: Preferences) {
        val target = file() ?: return
        runCatching {
            val newJson = encode(prefs)
            val previousJson = if (target.exists()) {
                runCatching { target.readText() }.getOrNull()
            } else {
                null
            }
            val previousCount = previousJson?.let {
                runCatching {
                    (Json.parseToJsonElement(it) as? JsonObject)?.size ?: 0
                }.getOrDefault(0)
            } ?: 0
            if (!shouldWriteBackup(
                    previousCount, userKeyCount(prefs), previousJson, newJson,
                )
            ) return
            val tmp = File(target.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(newJson)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    fun read(): Preferences {
        val target = file() ?: return mutablePreferencesOf()
        if (!target.exists()) return mutablePreferencesOf()
        val json = runCatching { target.readText() }.getOrNull()
            ?: return mutablePreferencesOf()
        return decode(json)
    }
}

/** Salvage decoders: one bad entry/field must not wipe the rest. */
object StoreRecovery {

    inline fun <reified T> salvageList(
        json: Json,
        raw: String?,
    ): List<T> {
        if (raw.isNullOrBlank()) return emptyList()
        runCatching {
            return json.decodeFromString<List<T>>(raw)
        }
        val array = runCatching {
            Json.parseToJsonElement(raw) as? JsonArray
        }.getOrNull() ?: return emptyList()
        return array.mapNotNull { element ->
            runCatching { json.decodeFromJsonElement(serializer<T>(), element) }
                .getOrNull()
        }
    }

    fun <T> salvageList(
        json: Json,
        raw: String?,
        serializer: kotlinx.serialization.KSerializer<T>,
    ): List<T> {
        if (raw.isNullOrBlank()) return emptyList()
        runCatching {
            return json.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(serializer), raw,
            )
        }
        val array = runCatching {
            Json.parseToJsonElement(raw) as? JsonArray
        }.getOrNull() ?: return emptyList()
        return array.mapNotNull { element ->
            runCatching { json.decodeFromJsonElement(serializer, element) }
                .getOrNull()
        }
    }

    fun salvageSettings(json: Json, raw: String?): AppSettings {
        if (raw.isNullOrBlank()) return AppSettings()
        runCatching {
            return migrateSettings(
                json.decodeFromString<AppSettings>(raw),
            )
        }
        val obj = runCatching {
            Json.parseToJsonElement(raw) as? JsonObject
        }.getOrNull() ?: return AppSettings()
        // Rebuild field by field: keep fields that decode, drop the rest.
        val kept = mutableMapOf<String, kotlinx.serialization.json.JsonElement>()
        for ((name, value) in obj) {
            val probe = JsonObject(mapOf(name to value))
            val ok = runCatching {
                json.decodeFromJsonElement(serializer<AppSettings>(), probe)
            }.isSuccess
            if (ok) kept[name] = value
        }
        return migrateSettings(
            runCatching {
                json.decodeFromJsonElement(
                    serializer<AppSettings>(), JsonObject(kept),
                )
            }.getOrDefault(AppSettings()),
        )
    }

    /**
     * Schema 5: Accent Cards becomes the title-card default
     * (Mohammed 2026-12-29). The old Art Colour default
     * (schema <= 4, stored omitted as the then-default)
     * migrates once to Accent; explicit Classic sticks.
     * After migration an explicit Art Colour choice is
     * non-default, stored, and sticks at schema 5.
     *
     * Schema 4: Deep Ocean Glow replaces the removed Midnight
     * Aurora as the default accent. Midnight (schema <= 3) and
     * the older indigo default (schema < 3) migrate once; an
     * explicit schema-3 indigo and every other stored accent
     * are preserved, as is dynamic colour. Unknown values fall
     * back to Deep Ocean at any schema. Per-viewer accents are
     * handled by ViewerProfiles.sanitized, whose
     * accentDefaultVersion marker lets a later explicit choice
     * stick.
     */
    private fun migrateSettings(settings: AppSettings): AppSettings =
        settings.copy(
            accent = when {
                settings.schemaVersion < 4 &&
                    settings.accent == "midnight" ->
                    AppSettings.DEFAULT_ACCENT
                settings.schemaVersion < 3 &&
                    settings.accent == "indigo" ->
                    AppSettings.DEFAULT_ACCENT
                settings.accent in AppSettings.ACCENTS ->
                    settings.accent
                else -> AppSettings.DEFAULT_ACCENT
            },
            titleCardStyle = if (
                settings.schemaVersion < 5 &&
                settings.titleCardStyle ==
                    TitleCardStyle.ART_COLOUR
            ) {
                TitleCardStyle.ACCENT
            } else {
                settings.titleCardStyle
            },
            schemaVersion = settings.schemaVersion.coerceAtLeast(5),
        )

    fun salvageStringMap(json: Json, raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        val obj = runCatching {
            Json.parseToJsonElement(raw) as? JsonObject
        }.getOrNull() ?: return emptyMap()
        // Lenient decoding would coerce numbers/booleans to strings;
        // only trust the fast path when every value really is one.
        if (obj.values.all { it is JsonPrimitive && it.isString }) {
            runCatching {
                return json.decodeFromString<Map<String, String>>(raw)
            }
        }
        return obj.entries.mapNotNull { (name, value) ->
            val prim = value as? JsonPrimitive ?: return@mapNotNull null
            if (!prim.isString) return@mapNotNull null
            name to prim.content
        }.toMap()
    }
}

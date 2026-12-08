package com.neo.novastream.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import java.io.File

private val Context.dataStore by preferencesDataStore(name = "novastream")

/**
 * All persistence: DataStore Preferences holding JSON blobs, plus per-profile
 * catalog cache files. Passwords only ever appear here AES-GCM encrypted.
 */
class Store(private val context: Context) {

    private object Keys {
        val PROFILES = stringPreferencesKey("profiles")
        val ACTIVE_PROFILE = stringPreferencesKey("active_profile")
        val SETTINGS = stringPreferencesKey("settings")
        val FAVORITES = stringPreferencesKey("favorites")
        val HISTORY = stringPreferencesKey("history")
        val CONTINUE = stringPreferencesKey("continue_watching")
        val DOWNLOADS = stringPreferencesKey("downloads")
    }

    private val json = JsonUtil.json

    val profiles: Flow<List<Profile>> = context.dataStore.data.map { prefs ->
        decodeList(prefs[Keys.PROFILES], Profile.serializer())
    }
    val activeProfileId: Flow<String> = context.dataStore.data.map { it[Keys.ACTIVE_PROFILE] ?: "" }
    val settings: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        prefs[Keys.SETTINGS]?.let {
            runCatching { json.decodeFromString(AppSettings.serializer(), it) }.getOrNull()
        } ?: AppSettings()
    }
    val favorites: Flow<List<FavItem>> = context.dataStore.data.map {
        decodeList(it[Keys.FAVORITES], FavItem.serializer())
    }
    val history: Flow<List<HistoryItem>> = context.dataStore.data.map {
        decodeList(it[Keys.HISTORY], HistoryItem.serializer())
    }
    val continueWatching: Flow<List<ContinueItem>> = context.dataStore.data.map {
        decodeList(it[Keys.CONTINUE], ContinueItem.serializer())
    }
    val downloads: Flow<List<DownloadEntry>> = context.dataStore.data.map {
        decodeList(it[Keys.DOWNLOADS], DownloadEntry.serializer())
    }

    private fun <T> decodeList(raw: String?, serializer: kotlinx.serialization.KSerializer<T>): List<T> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString(ListSerializer(serializer), raw) }
            .getOrDefault(emptyList())
    }

    private suspend fun <T> saveList(
        key: androidx.datastore.preferences.core.Preferences.Key<String>,
        list: List<T>,
        serializer: kotlinx.serialization.KSerializer<T>,
    ) {
        context.dataStore.edit { it[key] = json.encodeToString(ListSerializer(serializer), list) }
    }

    suspend fun saveProfiles(list: List<Profile>) = saveList(Keys.PROFILES, list, Profile.serializer())
    suspend fun saveFavorites(list: List<FavItem>) = saveList(Keys.FAVORITES, list, FavItem.serializer())
    suspend fun saveHistory(list: List<HistoryItem>) = saveList(Keys.HISTORY, list, HistoryItem.serializer())
    suspend fun saveContinue(list: List<ContinueItem>) = saveList(Keys.CONTINUE, list, ContinueItem.serializer())
    suspend fun saveDownloads(list: List<DownloadEntry>) = saveList(Keys.DOWNLOADS, list, DownloadEntry.serializer())

    suspend fun setActiveProfile(id: String) {
        context.dataStore.edit { it[Keys.ACTIVE_PROFILE] = id }
    }

    suspend fun saveSettings(settings: AppSettings) {
        context.dataStore.edit {
            it[Keys.SETTINGS] = json.encodeToString(AppSettings.serializer(), settings)
        }
    }

    suspend fun currentProfiles(): List<Profile> = profiles.first()
    suspend fun currentSettings(): AppSettings = settings.first()

    // ---- Catalog cache (files, one per profile) ----

    private fun cacheFile(profileId: String) = File(context.filesDir, "catalog_$profileId.json")

    fun loadCatalogCache(profileId: String): Catalog? {
        val file = cacheFile(profileId)
        if (!file.exists()) return null
        return runCatching {
            json.decodeFromString(Catalog.serializer(), file.readText())
        }.getOrNull()
    }

    fun saveCatalogCache(profileId: String, catalog: Catalog) {
        runCatching {
            cacheFile(profileId).writeText(json.encodeToString(Catalog.serializer(), catalog))
        }
    }

    fun clearCatalogCaches() {
        context.filesDir.listFiles { f -> f.name.startsWith("catalog_") }
            ?.forEach { runCatching { it.delete() } }
    }

    fun cacheSizeBytes(): Long =
        context.filesDir.listFiles { f -> f.name.startsWith("catalog_") }
            ?.sumOf { it.length() } ?: 0L

    companion object {
        val stringListSerializer = ListSerializer(String.serializer())
    }
}

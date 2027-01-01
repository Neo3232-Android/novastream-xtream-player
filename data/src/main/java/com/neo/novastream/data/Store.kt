package com.neo.novastream.data

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.serialization.builtins.ListSerializer
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream

private val Context.dataStore by preferencesDataStore(
    name = "novastream",
    // Corruption: restore the rolling backup instead of wiping
    // profiles/settings (see DataStoreBackup).
    corruptionHandler = ReplaceFileCorruptionHandler { DataStoreBackup.read() },
)

/**
 * Disposable-cache DataStore (structural phase 2). Ratings, cast,
 * photos and other refetchable blobs used to share the user-data
 * preferences file, so every Continue/settings edit rewrote
 * megabytes of cache JSON and every cache persist rewrote user
 * data. They now live in their own file; corruption correctly
 * degrades to empty because every value refetches. User data
 * never moves here. Rollback to v1.2.149 simply refetches these
 * caches; profiles/lists/settings are untouched.
 */
private val Context.cacheDataStore by preferencesDataStore(
    name = "novastream_cache",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/**
 * Audit2 #42: persistent DataStore IO failure must surface, not
 * retry forever with the UI never ready. After a few attempts
 * [Store.dataStoreError] flips true (diagnostics/UI can show it);
 * retries continue at the capped delay so a healed disk recovers
 * without a restart, and the flag clears on the next good read.
 */
private fun retryDelayMs(attempt: Long): Long =
    minOf(30_000L, 1_000L shl minOf(attempt, 5L).toInt())

/** DataStore reads that degrade to empty instead of crashing on IO corruption. */
private val Context.safeData
    // retryWhen, not catch+emit: catch completes the flow, so one
    // transient IO error killed every collector for the process
    // lifetime while saves kept succeeding (audit v1.2.83).
    get() = dataStore.data
        .map { prefs ->
            Store.clearDataStoreError()
            prefs
        }
        .retryWhen { e, attempt ->
            if (e is IOException) {
                if (attempt >= 3) Store.markDataStoreError()
                delay(retryDelayMs(attempt))
                true
            } else false
        }

private val Context.safeCacheData
    get() = cacheDataStore.data.retryWhen { e, attempt ->
        if (e is IOException) {
            delay(retryDelayMs(attempt))
            true
        } else false
    }

/**
 * All persistence: DataStore Preferences holding JSON blobs, plus per-profile
 * catalog cache files. Passwords only ever appear here AES-GCM encrypted.
 */
class Store(rawContext: Context) {

    // Never retain an Activity/Service passed in by a caller:
    // flows and the process-lifetime backup collector below
    // would otherwise keep that component (and its window /
    // view hierarchy) alive for the whole process.
    private val context: Context = rawContext.applicationContext
    private val catalogRoom by lazy { CatalogRoomStore.get(context) }

    private object Keys {
        val PROFILES = stringPreferencesKey("profiles")
        val ACTIVE_PROFILE = stringPreferencesKey("active_profile")
        val SETTINGS = stringPreferencesKey("settings")
        val FAVORITES = stringPreferencesKey("favorites")
        val HISTORY = stringPreferencesKey("history")
        val CONTINUE = stringPreferencesKey("continue_watching")
        val DOWNLOADS = stringPreferencesKey("downloads")
        val WATCHLIST = stringPreferencesKey("watchlist")
        val FAV_GROUPS = stringPreferencesKey("fav_groups")
        val HIDDEN_CATEGORIES = stringPreferencesKey("hidden_categories")
        val SEARCH_HISTORY = stringPreferencesKey("search_history")
        val WATCHED = stringPreferencesKey("watched")
        val REMINDERS = stringPreferencesKey("epg_reminders")
        val LAST_LIVE = stringPreferencesKey("last_live")
        val CAST_INDEX = stringPreferencesKey("cast_index")
        // v2: v1.2.3 cached photo misses (e.g. Chris Evans, whose
        // Wikipedia page is a disambiguation) must retry Wikidata-first.
        // v4 (v1.2.9): v3 cached director misses from before the TVmaze
        // source existed, so directors stayed initials while cast got
        // TMDB photos. Bump clears poisoned misses; cast repopulates
        // from TMDB, directors via TVmaze/Wikidata/Openverse.
        val PERSON_PHOTOS = stringPreferencesKey("person_photos_v4")
        val FILMOGRAPHY = stringPreferencesKey("filmography_v1")
        val TRAILER_CACHE = stringPreferencesKey("trailer_cache_v1")
        val CHANNEL_LOGOS = stringPreferencesKey("channel_logos_v1")
        val TITLE_CARD_COLORS = stringPreferencesKey("title_card_colors_v1")
        // v2 (v1.2.119): v1 cached network failures as 30-day
        // misses, hiding real ratings; bump refetches displayed
        // titles (network failures no longer cache as misses).
        val IMDB_RATINGS = stringPreferencesKey("imdb_ratings_v2")
        // v3 (v1.2.119): v2 cached exactly-9.5 titles (Breaking Bad)
        // as misses under the old >= 9.5 guard, and network failures
        // as 30-day misses; bump refetches displayed titles.
        val TMDB_RATINGS = stringPreferencesKey("tmdb_ratings_v3")
        val SKIP_SEGMENTS = stringPreferencesKey("skip_segments_v1")
        // v2 (v1.2.114): series cast now merges TVmaze all-seasons
        // characters; v1 entries lack departed regulars, refetch.
        val TMDB_CAST = stringPreferencesKey("tmdb_cast_v3")
        val BACKDROP_ART = stringPreferencesKey("backdrop_art_v1")
        val HOME_SNAPSHOT = stringPreferencesKey("home_snapshot_v1")
        val UPDATE_LAST_CHECK = stringPreferencesKey("update_last_check")
        val UPDATE_DISMISSED = stringPreferencesKey("update_dismissed")
        val CATALOG_SECTION_BYTES = stringPreferencesKey("catalog_section_bytes_v1")
        // detailKey -> "fetchedAtEpochMs\n<SeriesDetail JSON>":
        // instant episodes + Play colour on reopen/relaunch
        // (v1.2.133), refreshed in the background when stale.
        val SERIES_DETAIL_CACHE = stringPreferencesKey("series_detail_cache_v1")
        // Batch C: Like / Not for me / Hide taste signals.
        val TASTE_SIGNALS = stringPreferencesKey("taste_signals_v1")
        // Batch C: "profileId_SERIES_id" -> comma-joined new episode
        // ids (exact badges after a series detail refresh).
        val NEW_EPISODES = stringPreferencesKey("new_episodes_v1")
        // profile/server scope -> encoded series stamp baseline
        // (Discovery.SeriesStampBaseline). Disposable cache: losing
        // it reseeds silently with no badge flood.
        val SERIES_STAMP_BASELINES =
            stringPreferencesKey("series_stamp_baselines_v1")
        // Viewer profiles under each server profile, plus the
        // remembered active viewer per server ("serverId" ->
        // "viewerId"). Rows keep their own viewerId stamps.
        val VIEWER_PROFILES = stringPreferencesKey("viewer_profiles_v1")
        val ACTIVE_VIEWERS = stringPreferencesKey("active_viewers_v1")
        // imdbId -> Wikidata franchise members (P179 collection).
        val FRANCHISE_MEMBERS =
            stringPreferencesKey("franchise_members_v1")
        // Private Bridge (v1.2.190): opt-in encrypted sync state.
        // The pairing code inside is Keystore-encrypted; the shadow
        // is the last merged vault state for tombstone detection.
        val BRIDGE_STATE = stringPreferencesKey("bridge_state_v1")
        // Audit P2 (v1.2.227 integration): live recording rules +
        // jobs and multi-view layout. Device-local only — never
        // Bridge-synced (recordings/multi-view are in
        // CrossPlatformSync.LOCAL_ONLY / not a sync collection).
        val RECORDING_RULES = stringPreferencesKey("recording_rules_v1")
        val RECORDING_JOBS = stringPreferencesKey("recording_jobs_v1")
        // profileId -> MultiViewState JSON; profileId -> "1"/"0"
        // audio-follows-focus preference.
        val MULTIVIEW_STATES = stringPreferencesKey("multiview_states_v1")
        val MULTIVIEW_AUDIO_FOLLOW =
            stringPreferencesKey("multiview_audio_follow_v1")
        // Watch Together room to rejoin after process death
        // (integration K). Room code is Keystore-encrypted
        // before it lands here; cleared on Leave.
        val WATCH_TOGETHER_SESSION =
            stringPreferencesKey("watch_together_session_v1")
    }

    private val json = JsonUtil.json

    // Perf (v1.2.76): decode only when THIS key changes, off-main.
    // Before, any DataStore edit re-decoded every JSON blob on Main.
    private fun <T> keyFlow(
        key: androidx.datastore.preferences.core.Preferences.Key<String>,
        decode: (String?) -> T,
    ): Flow<T> = context.safeData.map { it[key] }
        .distinctUntilChanged()
        .map(decode)
        .flowOn(Dispatchers.Default)

    /**
     * Cache-key read with read-through migration: prefer the
     * cache store, fall back to the legacy main-store value
     * until the first post-upgrade write moves it. No startup
     * migration job races the ViewModel's immediate loads.
     */
    private fun <T> cacheKeyFlow(
        key: androidx.datastore.preferences.core.Preferences.Key<String>,
        decode: (String?) -> T,
    ): Flow<T> = combine(
        context.safeData.map { it[key] },
        context.safeCacheData.map { it[key] },
    ) { legacy, cached -> cached ?: legacy }
        .distinctUntilChanged()
        .map(decode)
        .flowOn(Dispatchers.Default)

    /**
     * Write a cache value to the cache store first; only after
     * that succeeds remove the legacy main-store copy. A failed
     * cache write leaves the legacy value untouched.
     */
    private suspend fun saveCacheString(
        key: androidx.datastore.preferences.core.Preferences.Key<String>,
        value: String,
    ) {
        context.cacheDataStore.edit { it[key] = value }
        context.dataStore.edit { it.remove(key) }
    }

    /**
     * SQLite-backed disposable string-map cache (structural
     * phase): row-per-entry in [CacheDb], diff writes, one-time
     * import from the cache/legacy DataStore blob on first touch.
     * The flow re-reads only when a save bumps the cache version.
     */
    private fun sqliteCacheFlow(
        key: androidx.datastore.preferences.core.Preferences.Key<String>,
    ): Flow<Map<String, String>> =
        cacheVersions.map { it[key.name] ?: 0L }
            .distinctUntilChanged()
            .map {
                ensureSqliteMigrated(key)
                CacheDb.get(context).readAll(key.name)
            }
            .flowOn(Dispatchers.IO)

    /**
     * Audit2 #35: migration is serialized per key and the
     * in-memory "done" mark lands only AFTER the import. Before,
     * the mark was set first, so a concurrent reader saw an empty
     * cache and a concurrent save could overwrite the import;
     * a failed import also never retried in this process.
     */
    private suspend fun ensureSqliteMigrated(
        key: androidx.datastore.preferences.core.Preferences.Key<String>,
    ) {
        if (synchronized(sqliteMigrated) { key.name in sqliteMigrated }) {
            return
        }
        sqliteMutex(key.name).withLock {
            if (synchronized(sqliteMigrated) {
                    key.name in sqliteMigrated
                }
            ) {
                return
            }
            val db = CacheDb.get(context)
            if (!db.isMigrated(key.name)) {
                // Import the DataStore blob (cache store wins over
                // legacy main store, same precedence as
                // cacheKeyFlow). Blobs stay FROZEN for rollback.
                val raw = runCatching {
                    context.safeCacheData.map { it[key] }.first()
                        ?: context.safeData.map { it[key] }.first()
                }.getOrNull()
                val entries = raw?.let {
                    StoreRecovery.salvageStringMap(json, it)
                }.orEmpty()
                if (entries.isNotEmpty() &&
                    !db.replaceAll(key.name, entries)
                ) {
                    // Import failed: stay unmarked so the next
                    // touch retries instead of serving empty.
                    AppLog.w("store") {
                        "sqlite cache migration failed: ${key.name}"
                    }
                    return
                }
                db.markMigrated(key.name)
                if (entries.isNotEmpty()) bumpCacheVersion(key.name)
            }
            synchronized(sqliteMigrated) { sqliteMigrated.add(key.name) }
        }
    }

    private fun bumpCacheVersion(name: String) {
        synchronized(cacheVersions) {
            cacheVersions.value =
                cacheVersions.value + (name to (cacheVersions.value[name] ?: 0L) + 1L)
        }
    }

    private suspend fun saveSqliteCache(
        key: androidx.datastore.preferences.core.Preferences.Key<String>,
        entries: Map<String, String>,
    ) {
        ensureSqliteMigrated(key)
        // Serialize replace+bump per key so an older save cannot
        // land after a newer one (audit2 #35/#36).
        sqliteMutex(key.name).withLock {
            if (CacheDb.get(context).replaceAll(key.name, entries)) {
                bumpCacheVersion(key.name)
            } else {
                AppLog.w("store") {
                    "sqlite cache save failed: ${key.name}"
                }
            }
        }
    }

    init {
        DataStoreBackup.dir = context.filesDir
        // Backup + migration run ONCE per process, not once per
        // Store instance: callers construct Store freely (the
        // download service used to build one per settings
        // refresh), and every instance previously launched its
        // own never-ending backup collector and re-ran the
        // credential-URL migration, multiplying collectors and
        // disk churn for the life of the process. The first
        // instance's applicationContext backs the collector;
        // later instances are plain readers/writers.
        if (processInitStarted.compareAndSet(false, true)) {
            // Rolling corruption backup of the raw stored
            // preferences, debounced so rapid edits don't
            // churn disk.
            processScope.launch {
                var pending: kotlinx.coroutines.Job? = null
                var firstPendingMs = 0L
                context.safeData.collect { prefs ->
                    // Audit2 #42: playback ticks edit DataStore
                    // more often than the 30s debounce, starving
                    // the backup forever. Cap the wait at 5 min
                    // from the first pending change.
                    val now = System.currentTimeMillis()
                    if (pending?.isActive != true) {
                        firstPendingMs = now
                    }
                    val waitMs = minOf(
                        30_000L,
                        300_000L - (now - firstPendingMs),
                    ).coerceAtLeast(0L)
                    pending?.cancel()
                    pending = processScope.launch {
                        kotlinx.coroutines.delay(waitMs)
                        DataStoreBackup.write(prefs)
                    }
                }
            }
            processScope.launch { migrateCredentialUrls() }
        }
    }

    /**
     * One-time (idempotent) migration: rewrite any legacy plaintext
     * credential-bearing URL through the encrypting save paths.
     */
    private suspend fun migrateCredentialUrls() {
        runCatching {
            val prefs = context.safeData.first()
            if (CredentialUrls.needsMigration(prefs[Keys.PROFILES], "m3uUrl") ||
                CredentialUrls.needsMigration(prefs[Keys.PROFILES], "server") ||
                CredentialUrls.needsMigration(prefs[Keys.PROFILES], "backupServer")
            ) {
                saveProfiles(
                    StoreRecovery.salvageList<Profile>(json, prefs[Keys.PROFILES])
                        .map { it.plainForm() },
                )
            }
            if (CredentialUrls.needsMigration(prefs[Keys.FAVORITES], "directUrl")) {
                saveFavorites(
                    StoreRecovery.salvageList<FavItem>(json, prefs[Keys.FAVORITES])
                        .map { it.plainForm() },
                )
            }
            if (CredentialUrls.needsMigration(prefs[Keys.WATCHLIST], "directUrl")) {
                saveWatchlist(
                    StoreRecovery.salvageList<FavItem>(json, prefs[Keys.WATCHLIST])
                        .map { it.plainForm() },
                )
            }
            if (CredentialUrls.needsMigration(prefs[Keys.WATCHED], "directUrl")) {
                saveWatched(
                    StoreRecovery.salvageList<FavItem>(json, prefs[Keys.WATCHED])
                        .map { it.plainForm() },
                )
            }
            if (CredentialUrls.needsMigration(prefs[Keys.HISTORY], "directUrl")) {
                saveHistory(
                    StoreRecovery.salvageList<HistoryItem>(json, prefs[Keys.HISTORY])
                        .map { it.plainForm() },
                )
            }
            if (CredentialUrls.needsMigration(prefs[Keys.CONTINUE], "directUrl")) {
                saveContinue(
                    StoreRecovery.salvageList<ContinueItem>(json, prefs[Keys.CONTINUE])
                        .map { it.plainForm() },
                )
            }
            if (CredentialUrls.needsMigration(prefs[Keys.HOME_SNAPSHOT], "directUrl")) {
                prefs[Keys.HOME_SNAPSHOT]?.let { raw ->
                    runCatching {
                        json.decodeFromString(HomeSnapshot.serializer(), raw)
                    }.getOrNull()?.let { saveHomeSnapshot(it.plainForm()) }
                }
            }
            // Catalog caches: chunk-scan for a plain directUrl/epgUrl
            // before paying a full decode+rewrite of a big catalog.
            val profileIds = StoreRecovery
                .salvageList<Profile>(json, prefs[Keys.PROFILES])
                .map { it.id }
            for (profileId in profileIds) {
                val file = cacheFile(profileId)
                if (!file.exists()) continue
                val needs = runCatching {
                    file.bufferedReader().use { reader ->
                        val buf = CharArray(64 * 1024)
                        var tail = ""
                        var found = false
                        while (true) {
                            val read = reader.read(buf)
                            if (read < 0) break
                            val chunk = tail + String(buf, 0, read)
                            if (CredentialUrls.needsMigration(chunk, "directUrl") ||
                                CredentialUrls.needsMigration(chunk, "epgUrl") ||
                                CredentialUrls.needsMigration(chunk, "catchupSource")
                            ) {
                                found = true
                                break
                            }
                            tail = chunk.takeLast(64)
                        }
                        found
                    }
                }.getOrDefault(false)
                if (needs) {
                    loadCatalogCache(profileId)?.let { catalog ->
                        saveCatalogCache(profileId, catalog)
                    }
                }
            }
        }
    }

    // --- Credential-bearing URLs encrypted at rest -----------------
    // Callers always see plain values; encryption happens only at
    // the storage boundary. Legacy plain values read back unchanged
    // and are rewritten encrypted by migrateCredentialUrls()/saves.

    private fun encUrl(value: String): String =
        CredentialUrls.encrypt(value, Crypto::encryptValue)

    private fun decUrl(value: String): String =
        CredentialUrls.decrypt(value, Crypto::decryptValue)

    private fun Profile.storedForm(): Profile = copy(
        server = encUrl(server),
        m3uUrl = encUrl(m3uUrl),
        backupServer = encUrl(backupServer),
    )

    private fun Profile.plainForm(): Profile = copy(
        server = decUrl(server),
        m3uUrl = decUrl(m3uUrl),
        backupServer = decUrl(backupServer),
    )

    private fun FavItem.storedForm(): FavItem =
        if (directUrl.isBlank()) this else copy(directUrl = encUrl(directUrl))

    private fun FavItem.plainForm(): FavItem =
        if (directUrl.isBlank()) this else copy(directUrl = decUrl(directUrl))

    private fun HistoryItem.storedForm(): HistoryItem =
        if (directUrl.isBlank()) this else copy(directUrl = encUrl(directUrl))

    private fun HistoryItem.plainForm(): HistoryItem =
        if (directUrl.isBlank()) this else copy(directUrl = decUrl(directUrl))

    private fun ContinueItem.storedForm(): ContinueItem =
        if (directUrl.isBlank()) this else copy(directUrl = encUrl(directUrl))

    private fun ContinueItem.plainForm(): ContinueItem =
        if (directUrl.isBlank()) this else copy(directUrl = decUrl(directUrl))

    private fun StreamItem.storedForm(): StreamItem {
        if (directUrl.isBlank() && catchupSource.isBlank() &&
            httpHeaders.isEmpty() && stalkerCmd.isBlank()
        ) return this
        return copy(
            directUrl = encUrl(directUrl),
            catchupSource = encUrl(catchupSource),
            // A Stalker cmd can embed a tokenised URL: encrypt it
            // at rest like directUrl, never persist it plain.
            stalkerCmd = encUrl(stalkerCmd),
            httpHeaders = CredentialUrls.encryptHeaders(
                httpHeaders, Crypto::encryptValue,
            ),
        )
    }

    private fun StreamItem.plainForm(): StreamItem {
        if (directUrl.isBlank() && catchupSource.isBlank() &&
            httpHeaders.isEmpty() && stalkerCmd.isBlank()
        ) return this
        return copy(
            directUrl = decUrl(directUrl),
            catchupSource = decUrl(catchupSource),
            stalkerCmd = decUrl(stalkerCmd),
            httpHeaders = CredentialUrls.decryptHeaders(
                httpHeaders, Crypto::decryptValue,
            ),
        )
    }

    private fun Catalog.storedForm(): Catalog = copy(
        live = live.map { it.storedForm() },
        vod = vod.map { it.storedForm() },
        series = series.map { it.storedForm() },
        epgUrl = encUrl(epgUrl),
    )

    private fun Catalog.plainForm(): Catalog = copy(
        live = live.map { it.plainForm() },
        vod = vod.map { it.plainForm() },
        series = series.map { it.plainForm() },
        epgUrl = decUrl(epgUrl),
    )

    private fun HomeSnapshot.storedForm(): HomeSnapshot = copy(
        hero = hero.map { it.storedForm() },
        recentlyAdded = recentlyAdded.map { it.storedForm() },
        topRated = topRated.map { it.storedForm() },
        spotlight = spotlight.map { it.storedForm() },
        smartCollections = smartCollections.map { row ->
            row.copy(items = row.items.map { it.storedForm() })
        },
        discoveryRecommendations = discoveryRecommendations.map {
            it.copy(item = it.item.storedForm())
        },
        discoveryRows = discoveryRows.map { row ->
            row.copy(items = row.items.map {
                it.copy(item = it.item.storedForm())
            })
        },
    )

    private fun HomeSnapshot.plainForm(): HomeSnapshot = copy(
        hero = hero.map { it.plainForm() },
        recentlyAdded = recentlyAdded.map { it.plainForm() },
        topRated = topRated.map { it.plainForm() },
        spotlight = spotlight.map { it.plainForm() },
        smartCollections = smartCollections.map { row ->
            row.copy(items = row.items.map { it.plainForm() })
        },
        discoveryRecommendations = discoveryRecommendations.map {
            it.copy(item = it.item.plainForm())
        },
        discoveryRows = discoveryRows.map { row ->
            row.copy(items = row.items.map {
                it.copy(item = it.item.plainForm())
            })
        },
    )

    val profiles: Flow<List<Profile>> =
        keyFlow(Keys.PROFILES) { raw -> decodeList(raw, Profile.serializer()).map { it.plainForm() } }
    val activeProfileId: Flow<String> = keyFlow(Keys.ACTIVE_PROFILE) { it ?: "" }
    val settings: Flow<AppSettings> = keyFlow(Keys.SETTINGS) { raw ->
        StoreRecovery.salvageSettings(json, raw)
    }
    val favorites: Flow<List<FavItem>> = keyFlow(Keys.FAVORITES) { raw -> decodeList(raw, FavItem.serializer()).map { it.plainForm() } }
    val history: Flow<List<HistoryItem>> = keyFlow(Keys.HISTORY) { raw -> decodeList(raw, HistoryItem.serializer()).map { it.plainForm() } }
    val continueWatching: Flow<List<ContinueItem>> = keyFlow(Keys.CONTINUE) { raw -> decodeList(raw, ContinueItem.serializer()).map { it.plainForm() } }
    val downloads: Flow<List<DownloadEntry>> = keyFlow(Keys.DOWNLOADS) { decodeList(it, DownloadEntry.serializer()) }
    val bridgeState: Flow<BridgeLocalState> = keyFlow(Keys.BRIDGE_STATE) { raw ->
        raw?.let {
            runCatching {
                BridgeCrypto.json.decodeFromString(
                    BridgeLocalState.serializer(), it,
                )
            }.getOrNull()
        } ?: BridgeLocalState()
    }
    val watchlist: Flow<List<FavItem>> = keyFlow(Keys.WATCHLIST) { raw -> decodeList(raw, FavItem.serializer()).map { it.plainForm() } }
    val favGroups: Flow<List<FavGroup>> = keyFlow(Keys.FAV_GROUPS) { decodeList(it, FavGroup.serializer()) }
    val hiddenCategories: Flow<List<HiddenCategory>> = keyFlow(Keys.HIDDEN_CATEGORIES) { decodeList(it, HiddenCategory.serializer()) }
    val searchHistory: Flow<List<String>> = keyFlow(Keys.SEARCH_HISTORY) { decodeList(it, kotlinx.serialization.serializer<String>()) }
    val watched: Flow<List<FavItem>> = keyFlow(Keys.WATCHED) { raw -> decodeList(raw, FavItem.serializer()).map { it.plainForm() } }
    val reminders: Flow<List<EpgReminder>> = keyFlow(Keys.REMINDERS) { decodeList(it, EpgReminder.serializer()) }
    val lastLiveKey: Flow<String> = keyFlow(Keys.LAST_LIVE) { it ?: "" }
    /** Encrypted persisted Watch Together session ("" = none). */
    val watchTogetherSession: Flow<String> =
        keyFlow(Keys.WATCH_TOGETHER_SESSION) { it ?: "" }
    /** Epoch ms of the last in-app update check (throttled to 6h). */
    val updateLastCheck: Flow<Long> =
        keyFlow(Keys.UPDATE_LAST_CHECK) { it?.toLongOrNull() ?: 0L }
    /** "version|epochMs" of the update the user tapped Later on. */
    val updateDismissed: Flow<String> = keyFlow(Keys.UPDATE_DISMISSED) { it ?: "" }
    val castIndex: Flow<List<CastIndexEntry>> = cacheKeyFlow(Keys.CAST_INDEX) { decodeList(it, CastIndexEntry.serializer()) }
    /** personKey -> photo URL; "!epochDay" = genuine miss, "~epochMs" = network error (retry soon). */
    val personPhotos: Flow<Map<String, String>> =
        sqliteCacheFlow(Keys.PERSON_PHOTOS)

    /** personKey -> cached external filmography (Wikidata credits). */
    val filmography: Flow<Map<String, FilmographyCacheEntry>> =
        cacheKeyFlow(Keys.FILMOGRAPHY) { raw0 ->
            raw0?.let { raw ->
                runCatching {
                    json.decodeFromString(
                        kotlinx.serialization.builtins.MapSerializer(
                            kotlinx.serialization.serializer<String>(),
                            FilmographyCacheEntry.serializer(),
                        ), raw,
                    )
                }.getOrElse {
                    val obj = runCatching {
                        kotlinx.serialization.json.Json.parseToJsonElement(raw)
                            as? kotlinx.serialization.json.JsonObject
                    }.getOrNull()
                    obj?.entries?.mapNotNull { (name, value) ->
                        runCatching {
                            name to json.decodeFromJsonElement(
                                FilmographyCacheEntry.serializer(), value,
                            )
                        }.getOrNull()
                    }?.toMap() ?: emptyMap()
                }
            } ?: emptyMap()
        }

    suspend fun saveFilmography(map: Map<String, FilmographyCacheEntry>) {
        // Entry cap AND byte budget: one prolific actor can carry
        // hundreds of credits, so 500 entries alone is not a bound.
        val capped = LinkedHashMap(
            if (map.size > 500) map.entries.drop(map.size - 500)
                .associate { it.key to it.value } else map,
        )
        fun estimate(entry: Map.Entry<String, FilmographyCacheEntry>): Long =
            entry.key.length.toLong() + entry.value.qid.length + 32L +
                entry.value.entries.sumOf { it.title.length.toLong() + 48L }
        var bytes = capped.entries.sumOf { estimate(it) }
        val iterator = capped.entries.iterator()
        while (bytes > 4L * 1024 * 1024 && iterator.hasNext()) {
            bytes -= estimate(iterator.next())
            iterator.remove()
        }
        saveCacheString(
            Keys.FILMOGRAPHY,
            json.encodeToString(
                kotlinx.serialization.builtins.MapSerializer(
                    kotlinx.serialization.serializer<String>(),
                    FilmographyCacheEntry.serializer(),
                ), capped,
            ),
        )
    }

    /** "titleKey|year" -> "videoId|title|channel" chosen trailer. */
    val trailerCache: Flow<Map<String, String>> =
        sqliteCacheFlow(Keys.TRAILER_CACHE)

    suspend fun saveTrailerCache(map: Map<String, String>) =
        saveStringMap(
            Keys.TRAILER_CACHE, map, 1000, cache = true,
            maxBytes = 2L * 1024 * 1024,
        )

    private fun stringMapFlow(
        key: androidx.datastore.preferences.core.Preferences.Key<String>,
        cache: Boolean = false,
    ): Flow<Map<String, String>> =
        if (cache) {
            sqliteCacheFlow(key)
        } else {
            keyFlow(key) { raw ->
                StoreRecovery.salvageStringMap(json, raw)
            }
        }

    private suspend fun saveStringMap(
        key: androidx.datastore.preferences.core.Preferences.Key<String>,
        map: Map<String, String>,
        cap: Int,
        cache: Boolean = false,
        maxBytes: Long = 4L * 1024 * 1024,
        ratingCache: Boolean = false,
    ) {
        // Count cap AND byte budget (see trimStringCacheBytes):
        // JSON-list values make count-only caps meaningless.
        // Rating caches trim by resolve age (audit1 #34),
        // not map iteration (shard/hash) order.
        val capped = if (ratingCache) {
            trimRatingCache(map, cap, maxBytes)
        } else {
            trimStringCacheBytes(map, cap, maxBytes)
        }
        if (cache) {
            // Row-per-entry SQLite, diff write (see CacheDb).
            withContext(Dispatchers.IO) { saveSqliteCache(key, capped) }
        } else {
            val encoded = json.encodeToString(
                kotlinx.serialization.builtins.MapSerializer(
                    kotlinx.serialization.serializer<String>(),
                    kotlinx.serialization.serializer<String>(),
                ), capped,
            )
            context.dataStore.edit { it[key] = encoded }
        }
    }

    val channelLogos: Flow<Map<String, String>> get() = stringMapFlow(Keys.CHANNEL_LOGOS, cache = true)
    val imdbRatings: Flow<Map<String, String>> get() = stringMapFlow(Keys.IMDB_RATINGS, cache = true)

    suspend fun saveChannelLogos(map: Map<String, String>) =
        saveStringMap(Keys.CHANNEL_LOGOS, map, 5000, cache = true, maxBytes = 2L * 1024 * 1024)

    val titleCardColors: Flow<Map<String, String>> get() = stringMapFlow(Keys.TITLE_CARD_COLORS, cache = true)

    suspend fun saveTitleCardColors(map: Map<String, String>) =
        saveStringMap(Keys.TITLE_CARD_COLORS, map, 5000, cache = true, maxBytes = 2L * 1024 * 1024)

    // 20k cap (v1.2.122): rating prefetch caches Home + recent
    // catalog titles so chips are instant while scrolling; the
    // old 5k cap evicted prefetched ratings before they were seen.
    suspend fun saveImdbRatings(map: Map<String, String>) =
        saveStringMap(
            Keys.IMDB_RATINGS, map, 20_000, cache = true,
            ratingCache = true,
        )

    val tmdbRatings: Flow<Map<String, String>> get() = stringMapFlow(Keys.TMDB_RATINGS, cache = true)

    suspend fun saveTmdbRatings(map: Map<String, String>) =
        saveStringMap(
            Keys.TMDB_RATINGS, map, 20_000, cache = true,
            ratingCache = true,
        )

    /** "imdbId|s|e" -> intro/credits timestamps (see SkipSegments). */
    val skipSegments: Flow<Map<String, String>> get() = stringMapFlow(Keys.SKIP_SEGMENTS, cache = true)

    suspend fun saveSkipSegments(map: Map<String, String>) =
        saveStringMap(Keys.SKIP_SEGMENTS, map, 5000, cache = true, maxBytes = 2L * 1024 * 1024)

    /** imdbId/titleKey -> JSON list of TMDB cast (photos+characters). */
    val tmdbCast: Flow<Map<String, String>> get() = stringMapFlow(Keys.TMDB_CAST, cache = true)

    suspend fun saveTmdbCast(map: Map<String, String>) =
        saveStringMap(Keys.TMDB_CAST, map, 2000, cache = true, maxBytes = 8L * 1024 * 1024)

    /** detailKey -> "fetchedAt\nSeriesDetail JSON" (instant series open). */
    val seriesDetailCache: Flow<Map<String, String>> get() =
        stringMapFlow(Keys.SERIES_DETAIL_CACHE, cache = true)

    suspend fun saveSeriesDetailCache(map: Map<String, String>) =
        saveStringMap(Keys.SERIES_DETAIL_CACHE, map, 40, cache = true, maxBytes = 8L * 1024 * 1024)

    /** Like / Not for me / Hide signals (Batch C, per profile). */
    val tasteSignals: Flow<List<TasteEntry>> =
        keyFlow(Keys.TASTE_SIGNALS) { decodeList(it, TasteEntry.serializer()) }

    suspend fun saveTasteSignals(list: List<TasteEntry>) =
        // Sanity cap only: the ViewModel caps each viewer's
        // slice, so this must never evict another viewer's
        // signals when one viewer's list grows.
        saveList(Keys.TASTE_SIGNALS, list.takeLast(10_000), TasteEntry.serializer())

    /** Viewer profiles for every server (see ViewerProfiles). */
    val viewerProfiles: Flow<List<ViewerProfile>> =
        keyFlow(Keys.VIEWER_PROFILES) { raw ->
            decodeList(raw, ViewerProfile.serializer())
                .mapNotNull { ViewerProfiles.sanitized(it) }
        }

    suspend fun saveViewerProfiles(list: List<ViewerProfile>) =
        saveList(
            Keys.VIEWER_PROFILES, list.take(200),
            ViewerProfile.serializer(),
        )

    /** serverProfileId -> remembered active viewerId. */
    val activeViewers: Flow<Map<String, String>> get() =
        stringMapFlow(Keys.ACTIVE_VIEWERS)

    suspend fun saveActiveViewers(map: Map<String, String>) =
        saveStringMap(Keys.ACTIVE_VIEWERS, map, 200)

    /** "profileId_SERIES_id" -> comma-joined new episode ids. */
    val newEpisodes: Flow<Map<String, String>> get() =
        stringMapFlow(Keys.NEW_EPISODES)

    suspend fun saveNewEpisodes(map: Map<String, String>) =
        saveStringMap(Keys.NEW_EPISODES, map, 200)

    /** profile/server scope -> encoded series stamp baseline. */
    val seriesStampBaselines: Flow<Map<String, String>> get() =
        stringMapFlow(Keys.SERIES_STAMP_BASELINES, cache = true)

    suspend fun saveSeriesStampBaselines(map: Map<String, String>) =
        saveStringMap(
            Keys.SERIES_STAMP_BASELINES, map, 20,
            cache = true, maxBytes = 16L * 1024 * 1024,
        )

    /** Legacy BackdropArt map (retired batch 5/6): read once
     *  to seed ArtRecords, then cleared; never written again
     *  except the clearing write. */
    val backdropArt: Flow<Map<String, String>> get() = stringMapFlow(Keys.BACKDROP_ART, cache = true)

    suspend fun saveBackdropArt(map: Map<String, String>) =
        saveStringMap(Keys.BACKDROP_ART, map, 5000, cache = true, maxBytes = 2L * 1024 * 1024)

    /** imdbId -> "epochDay\n<members JSON>" (WikidataFranchise). */
    val franchiseMembers: Flow<Map<String, String>> get() =
        stringMapFlow(Keys.FRANCHISE_MEMBERS, cache = true)

    suspend fun saveFranchiseMembers(map: Map<String, String>) =
        saveStringMap(Keys.FRANCHISE_MEMBERS, map, 2000, cache = true)

    /** Last Home rows, for instant first paint on relaunch. */
    val homeSnapshot: Flow<HomeSnapshot?> = keyFlow(Keys.HOME_SNAPSHOT) { raw0 ->
        raw0?.let { raw ->
            runCatching {
                json.decodeFromString(HomeSnapshot.serializer(), raw).plainForm()
            }.getOrNull()
        }
    }

    suspend fun saveHomeSnapshot(snapshot: HomeSnapshot) {
        val capped = snapshot.copy(
            hero = snapshot.hero.take(5),
            recentlyAdded = snapshot.recentlyAdded.take(20),
            topRated = snapshot.topRated.take(20),
            spotlight = snapshot.spotlight.take(20),
            discoveryRecommendations =
                snapshot.discoveryRecommendations.take(18),
            discoveryRows = snapshot.discoveryRows.take(4).map {
                it.copy(items = it.items.take(18))
            },
        )
        context.dataStore.edit {
            it[Keys.HOME_SNAPSHOT] =
                json.encodeToString(HomeSnapshot.serializer(), capped.storedForm())
        }
    }

    private fun <T> decodeList(raw: String?, serializer: kotlinx.serialization.KSerializer<T>): List<T> {
        if (raw.isNullOrBlank()) return emptyList()
        // Salvage: one bad entry must not wipe the whole list.
        return StoreRecovery.salvageList(json, raw, serializer)
    }

    private suspend fun <T> saveList(
        key: androidx.datastore.preferences.core.Preferences.Key<String>,
        list: List<T>,
        serializer: kotlinx.serialization.KSerializer<T>,
    ) {
        context.dataStore.edit { it[key] = json.encodeToString(ListSerializer(serializer), list) }
    }

    private suspend fun <T> saveCacheList(
        key: androidx.datastore.preferences.core.Preferences.Key<String>,
        list: List<T>,
        serializer: kotlinx.serialization.KSerializer<T>,
        maxBytes: Long,
    ) {
        var capped = list
        var encoded = json.encodeToString(ListSerializer(serializer), capped)
        // Byte budget: drop eldest entries until the encoded
        // blob fits. Halving keeps this O(log n) encodes.
        while (encoded.toByteArray(Charsets.UTF_8).size > maxBytes &&
            capped.isNotEmpty()
        ) {
            capped = capped.drop(maxOf(1, capped.size / 4))
            encoded = json.encodeToString(ListSerializer(serializer), capped)
        }
        saveCacheString(key, encoded)
    }

    suspend fun saveProfiles(list: List<Profile>) = saveList(Keys.PROFILES, list.map { it.storedForm() }, Profile.serializer())
    suspend fun saveFavorites(list: List<FavItem>) = saveList(Keys.FAVORITES, list.map { it.storedForm() }, FavItem.serializer())
    suspend fun saveHistory(list: List<HistoryItem>) = saveList(Keys.HISTORY, list.map { it.storedForm() }, HistoryItem.serializer())
    suspend fun saveContinue(list: List<ContinueItem>) = saveList(Keys.CONTINUE, list.map { it.storedForm() }, ContinueItem.serializer())

    /**
     * Continue + History in ONE DataStore edit (structural
     * polish): playback ticks mirror progress into both lists,
     * and two sequential edits rewrote the whole preferences
     * file twice per tick. Encoding happens before the edit so
     * a serialization failure cannot half-write either key.
     */
    suspend fun saveContinueAndHistory(
        continueWatching: List<ContinueItem>,
        history: List<HistoryItem>,
    ) {
        val continueJson = json.encodeToString(
            ListSerializer(ContinueItem.serializer()),
            continueWatching.map { it.storedForm() },
        )
        val historyJson = json.encodeToString(
            ListSerializer(HistoryItem.serializer()),
            history.map { it.storedForm() },
        )
        context.dataStore.edit {
            it[Keys.CONTINUE] = continueJson
            it[Keys.HISTORY] = historyJson
        }
    }
    /**
     * Whole backup import in ONE DataStore edit (structural
     * phase): the old sequential saves could half-apply an
     * import if the process died or a later save failed.
     * Everything is encoded BEFORE the edit, so a serialization
     * failure writes nothing. Caps mirror the individual saves.
     */
    suspend fun saveImportBatch(
        profiles: List<Profile>,
        activeProfileId: String?,
        settings: AppSettings,
        viewerProfiles: List<ViewerProfile>,
        activeViewers: Map<String, String>,
        tasteSignals: List<TasteEntry>,
        favorites: List<FavItem>,
        continueWatching: List<ContinueItem>,
        history: List<HistoryItem>,
        watched: List<FavItem>,
        favGroups: List<FavGroup>,
        hiddenCategories: List<HiddenCategory>,
        searchHistory: List<String>,
        reminders: List<EpgReminder>,
        downloads: List<DownloadEntry>,
    ) {
        fun <T> encodeList(
            list: List<T>,
            serializer: kotlinx.serialization.KSerializer<T>,
        ): String = json.encodeToString(ListSerializer(serializer), list)
        val stringMap = kotlinx.serialization.builtins.MapSerializer(
            kotlinx.serialization.serializer<String>(),
            kotlinx.serialization.serializer<String>(),
        )
        val encoded: List<
            androidx.datastore.preferences.core.Preferences.Pair<String>,
            > = listOf(
            Keys.PROFILES to encodeList(
                profiles.map { it.storedForm() }, Profile.serializer(),
            ),
            Keys.SETTINGS to json.encodeToString(
                AppSettings.serializer(),
                settings.copy(schemaVersion = 5),
            ),
            Keys.VIEWER_PROFILES to encodeList(
                viewerProfiles.take(200), ViewerProfile.serializer(),
            ),
            Keys.ACTIVE_VIEWERS to json.encodeToString(
                stringMap,
                trimStringCacheBytes(activeViewers, 200, 256L * 1024),
            ),
            Keys.TASTE_SIGNALS to encodeList(
                tasteSignals.takeLast(10_000), TasteEntry.serializer(),
            ),
            Keys.FAVORITES to encodeList(
                favorites.map { it.storedForm() }, FavItem.serializer(),
            ),
            Keys.CONTINUE to encodeList(
                continueWatching.map { it.storedForm() },
                ContinueItem.serializer(),
            ),
            Keys.HISTORY to encodeList(
                history.map { it.storedForm() }, HistoryItem.serializer(),
            ),
            Keys.WATCHED to encodeList(
                watched.map { it.storedForm() }, FavItem.serializer(),
            ),
            Keys.FAV_GROUPS to encodeList(
                favGroups, FavGroup.serializer(),
            ),
            Keys.HIDDEN_CATEGORIES to encodeList(
                hiddenCategories, HiddenCategory.serializer(),
            ),
            Keys.SEARCH_HISTORY to encodeList(
                searchHistory, kotlinx.serialization.serializer<String>(),
            ),
            Keys.REMINDERS to encodeList(
                reminders, EpgReminder.serializer(),
            ),
            Keys.DOWNLOADS to encodeList(
                downloads, DownloadEntry.serializer(),
            ),
        )
        context.dataStore.edit { prefs ->
            prefs.putAll(*encoded.toTypedArray())
            if (!activeProfileId.isNullOrBlank()) {
                prefs[Keys.ACTIVE_PROFILE] = activeProfileId
            }
        }
    }

    /** Audit2 #9: Bridge apply in ONE DataStore edit instead
     *  of ~8 sequential whole-list saves an edit could race. */
    suspend fun saveBridgeBatch(
        profiles: List<Profile>?,
        hiddenCategories: List<HiddenCategory>,
        watched: List<FavItem>,
        favGroups: List<FavGroup>,
        tasteSignals: List<TasteEntry>,
        favorites: List<FavItem>,
        continueWatching: List<ContinueItem>,
        history: List<HistoryItem>,
        settings: AppSettings,
        viewers: List<ViewerProfile>,
    ) {
        fun <T> encodeList(
            list: List<T>,
            serializer: kotlinx.serialization.KSerializer<T>,
        ): String = json.encodeToString(ListSerializer(serializer), list)
        val encoded = mutableListOf<
            androidx.datastore.preferences.core.Preferences.Pair<String>,
        >()
        if (profiles != null) {
            encoded += Keys.PROFILES to encodeList(
                profiles.map { it.storedForm() }, Profile.serializer(),
            )
        }
        encoded += listOf(
            Keys.HIDDEN_CATEGORIES to encodeList(
                hiddenCategories, HiddenCategory.serializer(),
            ),
            Keys.WATCHED to encodeList(
                watched.map { it.storedForm() }, FavItem.serializer(),
            ),
            Keys.FAV_GROUPS to encodeList(
                favGroups, FavGroup.serializer(),
            ),
            Keys.TASTE_SIGNALS to encodeList(
                tasteSignals.takeLast(10_000), TasteEntry.serializer(),
            ),
            Keys.FAVORITES to encodeList(
                favorites.map { it.storedForm() }, FavItem.serializer(),
            ),
            Keys.CONTINUE to encodeList(
                continueWatching.map { it.storedForm() },
                ContinueItem.serializer(),
            ),
            Keys.HISTORY to encodeList(
                history.map { it.storedForm() }, HistoryItem.serializer(),
            ),
            Keys.SETTINGS to json.encodeToString(
                AppSettings.serializer(),
                settings.copy(schemaVersion = 5),
            ),
            Keys.VIEWER_PROFILES to encodeList(
                viewers.take(200), ViewerProfile.serializer(),
            ),
        )
        context.dataStore.edit { prefs ->
            prefs.putAll(*encoded.toTypedArray())
        }
    }

    suspend fun saveDownloads(list: List<DownloadEntry>) = saveList(Keys.DOWNLOADS, list, DownloadEntry.serializer())
    suspend fun saveBridgeState(state: BridgeLocalState) {
        context.dataStore.edit {
            it[Keys.BRIDGE_STATE] = BridgeCrypto.json.encodeToString(
                BridgeLocalState.serializer(), state,
            )
        }
    }
    suspend fun saveWatchlist(list: List<FavItem>) = saveList(Keys.WATCHLIST, list.map { it.storedForm() }, FavItem.serializer())
    suspend fun saveFavGroups(list: List<FavGroup>) = saveList(Keys.FAV_GROUPS, list, FavGroup.serializer())
    suspend fun saveHiddenCategories(list: List<HiddenCategory>) =
        saveList(Keys.HIDDEN_CATEGORIES, list, HiddenCategory.serializer())
    suspend fun saveSearchHistory(list: List<String>) =
        saveList(Keys.SEARCH_HISTORY, list, kotlinx.serialization.serializer<String>())
    suspend fun saveWatched(list: List<FavItem>) = saveList(Keys.WATCHED, list.map { it.storedForm() }, FavItem.serializer())
    suspend fun saveReminders(list: List<EpgReminder>) = saveList(Keys.REMINDERS, list, EpgReminder.serializer())

    // ---- Audit P2: recording + multi-view (device-local) ----

    val recordingRules: Flow<List<RecordingRule>> =
        keyFlow(Keys.RECORDING_RULES) {
            decodeList(it, RecordingRule.serializer())
        }

    suspend fun saveRecordingRules(list: List<RecordingRule>) =
        saveList(
            Keys.RECORDING_RULES, list.takeLast(200),
            RecordingRule.serializer(),
        )

    val recordingJobs: Flow<List<RecordingJob>> =
        keyFlow(Keys.RECORDING_JOBS) {
            decodeList(it, RecordingJob.serializer())
        }

    suspend fun saveRecordingJobs(list: List<RecordingJob>) =
        saveList(
            Keys.RECORDING_JOBS,
            // Scheduled/recording jobs are never evicted by the
            // cap; finished history keeps the newest 500.
            list.filter { !it.state.isTerminal } +
                list.filter { it.state.isTerminal }
                    .sortedByDescending { it.updatedAtMs }
                    .take(500),
            RecordingJob.serializer(),
        )

    /** profileId -> persisted multi-view layout/slots. A corrupt
     *  entry degrades to no saved layout for that profile only. */
    val multiViewStates: Flow<Map<String, MultiViewState>> =
        keyFlow(Keys.MULTIVIEW_STATES) { raw ->
            StoreRecovery.salvageStringMap(json, raw)
                .mapNotNull { (profileId, encoded) ->
                    runCatching {
                        json.decodeFromString(
                            MultiViewState.serializer(), encoded,
                        ).normalized()
                    }.getOrNull()?.let { profileId to it }
                }.toMap()
        }

    suspend fun saveMultiViewState(
        profileId: String,
        state: MultiViewState,
    ) {
        val current = multiViewStates.first().toMutableMap()
        current[profileId] = state.normalized()
        saveStringMap(
            Keys.MULTIVIEW_STATES,
            current.entries.toList().takeLast(50).associate { (id, value) ->
                id to json.encodeToString(
                    MultiViewState.serializer(), value,
                )
            },
            cap = 50,
        )
    }

    /** profileId -> audio follows focus (default true). */
    val multiViewAudioFollow: Flow<Map<String, Boolean>> =
        keyFlow(Keys.MULTIVIEW_AUDIO_FOLLOW) { raw ->
            StoreRecovery.salvageStringMap(json, raw)
                .mapValues { it.value != "0" }
        }

    suspend fun saveMultiViewAudioFollow(
        profileId: String,
        follow: Boolean,
    ) {
        val current = multiViewAudioFollow.first().toMutableMap()
        current[profileId] = follow
        saveStringMap(
            Keys.MULTIVIEW_AUDIO_FOLLOW,
            current.entries.toList().takeLast(50).associate { (id, value) ->
                id to if (value) "1" else "0"
            },
            cap = 50,
        )
    }
    suspend fun saveCastIndex(list: List<CastIndexEntry>) =
        saveCacheList(
            Keys.CAST_INDEX, list.takeLast(100_000),
            CastIndexEntry.serializer(), 16L * 1024 * 1024,
        )
    suspend fun savePersonPhotos(map: Map<String, String>) =
        // Cap growth: most recent 2000 entries, byte-bounded.
        saveStringMap(
            Keys.PERSON_PHOTOS, map, 2000, cache = true,
            maxBytes = 2L * 1024 * 1024,
        )
    suspend fun setUpdateLastCheck(epochMs: Long) {
        context.dataStore.edit { it[Keys.UPDATE_LAST_CHECK] = epochMs.toString() }
    }

    suspend fun setUpdateDismissed(value: String) {
        context.dataStore.edit { it[Keys.UPDATE_DISMISSED] = value }
    }

    /** "profileId|wire2:step" -> wire bytes of last successful unit download. */
    suspend fun catalogSectionBytes(profileId: String): Map<String, Long> {
        val all = stringMapFlow(Keys.CATALOG_SECTION_BYTES).first()
        return all.entries.mapNotNull { (k, v) ->
            val step = k.removePrefix("$profileId|")
            if (step == k) null else v.toLongOrNull()?.let { step to it }
        }.toMap()
    }

    suspend fun saveCatalogSectionBytes(profileId: String, bytes: Map<String, Long>) {
        if (bytes.isEmpty()) return
        val all = stringMapFlow(Keys.CATALOG_SECTION_BYTES).first().toMutableMap()
        bytes.forEach { (step, size) ->
            if (size > 0) all["$profileId|$step"] = size.toString()
        }
        saveStringMap(Keys.CATALOG_SECTION_BYTES, all, 200)
    }

    suspend fun setLastLiveKey(key: String) {
        context.dataStore.edit { it[Keys.LAST_LIVE] = key }
    }

    suspend fun saveWatchTogetherSession(encrypted: String) {
        context.dataStore.edit {
            if (encrypted.isBlank()) {
                it.remove(Keys.WATCH_TOGETHER_SESSION)
            } else {
                it[Keys.WATCH_TOGETHER_SESSION] = encrypted
            }
        }
    }

    suspend fun setActiveProfile(id: String) {
        context.dataStore.edit { it[Keys.ACTIVE_PROFILE] = id }
    }

    suspend fun saveSettings(settings: AppSettings) {
        context.dataStore.edit {
            it[Keys.SETTINGS] = json.encodeToString(AppSettings.serializer(), settings.copy(schemaVersion = 5))
        }
    }

    // ---- Catalog cache (files, one per profile) ----

    /** Hashed filename: profile IDs can come from imported backups (path traversal). */
    private fun profileHash(profileId: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(profileId.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun cacheFile(profileId: String): File =
        File(context.filesDir, "catalog_${profileHash(profileId)}.json")

    suspend fun loadCatalogCache(profileId: String): Catalog? = withContext(Dispatchers.IO) {
        // File cache FIRST (v1.2.210): stream-decoding it is the
        // proven instant path. v1.2.207 loaded Room first, which
        // reconstructs ~60k items from per-row JSON payloads in
        // 1k-row pages before anything can paint — posters waited
        // on database work. Room is now only the fallback when
        // the file cache is missing/corrupt (rollback-safe).
        val file = cacheFile(profileId)
        if (!file.exists() || file.length() > MAX_CACHE_BYTES) {
            return@withContext runCatching {
                catalogRoom.load(profileHash(profileId))
            }.getOrNull()?.plainForm()
        }
        // LRU touch + trim other profiles (IO thread, cheap listing).
        runCatching { file.setLastModified(System.currentTimeMillis()) }
        trimCatalogCaches(keepName = file.name)
        // Stream-decode: readText()+decodeFromString held the whole ~60k
        // catalog as a String plus the object graph at the same time.
        try {
            BufferedInputStream(file.inputStream(), 64 * 1024).use { input ->
                CatalogCacheCodec.decode(input).plainForm()
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Corrupt file cache: try Room before giving up to a
            // network load. Errors (OOM) propagate.
            runCatching { catalogRoom.load(profileHash(profileId)) }
                .getOrNull()?.plainForm()
        }
    }

    // Serializes cache commit vs delete/clear: a load cancelled or
    // a profile deleted while its cache was still encoding must not
    // rename the tmp file in afterwards and resurrect the cache.

    suspend fun saveCatalogCache(
        profileId: String,
        catalog: Catalog,
        shouldCommit: () -> Boolean = { true },
    ) {
        withContext(Dispatchers.IO) {
            val target = cacheFile(profileId)
            // Unique tmp: concurrent saves from different Store
            // instances must never share/interleave one file.
            val tmp = File(
                context.filesDir,
                target.name + "." + java.util.UUID.randomUUID() + ".tmp",
            )
            try {
                // Stream-encode straight to disk; encodeToString built a
                // second copy of the entire catalog in memory.
                BufferedOutputStream(tmp.outputStream(), 64 * 1024).use { output ->
                    CatalogCacheCodec.encode(catalog.storedForm(), output)
                }
                synchronized(CATALOG_CACHE_LOCK) {
                    if (!shouldCommit() || tmp.length() > MAX_CACHE_BYTES) {
                        runCatching { tmp.delete() }
                        return@withContext
                    }
                    if (!tmp.renameTo(target)) {
                        tmp.inputStream().use { input ->
                            target.outputStream().use { output -> input.copyTo(output) }
                        }
                        tmp.delete()
                    }
                    // ~150 MB combined budget: catalogs share 50 MB,
                    // LRU-trim oldest other profiles (v1.2.50).
                    trimCatalogCaches(keepName = target.name)
                }
                if (shouldCommit()) {
                    // Room mirror is background warmth, never poster
                    // competition (v1.2.210): encoding/inserting
                    // ~60k rows right after a refresh competed with
                    // visible poster decode/scroll. The file cache
                    // above is already committed, so Room waits
                    // for scroll+poster idle and runs off this path.
                    val stored = catalog.storedForm()
                    val hash = profileHash(profileId)
                    val startedAtMs = System.currentTimeMillis()
                    // Audit2 #6: mirror save/delete/clear share
                    // one serialized process scope, in order.
                    MIRROR_SCOPE.launch {
                        PerformanceEngine.awaitAdmission(
                            PerformanceEngine.Lane.CATALOG,
                            staggerMs = 750L,
                        )
                        if (shouldCommit()) {
                            runCatching {
                                catalogRoom.save(hash, stored, startedAtMs)
                            }
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                runCatching { tmp.delete() }
                throw e
            } catch (e: Exception) {
                // Cache write failure is non-fatal: the fresh
                // catalog is already in memory and usable.
                runCatching { tmp.delete() }
            }
        }
    }

    /** One page of stored-form items from Room (LIMIT/OFFSET). */
    suspend fun catalogPage(
        profileId: String,
        type: ContentType,
        limit: Int,
        offset: Int,
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        runCatching {
            catalogRoom.page(profileHash(profileId), type, limit, offset)
                .map { it.plainForm() }
        }.getOrDefault(emptyList())
    }

    /**
     * True only when the Room mirror is exactly this catalog
     * generation (same fetchedAt + section counts). The mirror
     * is written in the background after a refresh (v1.2.210),
     * so right after a refresh it is legitimately stale: the
     * paging UI must keep using the in-memory list until the
     * mirror catches up, never page a previous catalog.
     */
    suspend fun roomCatalogAvailable(
        profileId: String,
        catalog: Catalog,
    ): Boolean = withContext(Dispatchers.IO) {
        if (profileId.isBlank()) return@withContext false
        val meta = runCatching {
            catalogRoom.meta(profileHash(profileId))
        }.getOrNull() ?: return@withContext false
        meta.fetchedAt == catalog.fetchedAt &&
            meta.liveCount == catalog.live.size &&
            meta.vodCount == catalog.vod.size &&
            meta.seriesCount == catalog.series.size &&
            meta.fingerprint ==
            CatalogRoomStore.fingerprint(catalog.storedForm())
    }

    /** One ordered Room page, plain form (see CatalogRoomStore). */
    suspend fun catalogItemsByIds(
        profileId: String,
        type: ContentType,
        itemIds: List<String>,
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        catalogRoom.itemsByIds(profileHash(profileId), type, itemIds)
            .map { it.plainForm() }
    }

    fun deleteCatalogCache(profileId: String) {
        MIRROR_SCOPE.launch {
            runCatching { catalogRoom.delete(profileHash(profileId)) }
        }
        synchronized(CATALOG_CACHE_LOCK) {
            runCatching { cacheFile(profileId).delete() }
            runCatching {
                File(context.filesDir, cacheFile(profileId).name + ".tmp").delete()
            }
            // Prepared browse snapshots belong to the profile too.
            val prefix = browseSnapshotPrefix(profileId)
            context.filesDir.listFiles { f -> f.name.startsWith(prefix) }
                ?.forEach { runCatching { it.delete() } }
        }
    }

    fun clearCatalogCaches() {
        MIRROR_SCOPE.launch {
            runCatching { catalogRoom.clear() }
        }
        synchronized(CATALOG_CACHE_LOCK) {
            context.filesDir.listFiles { f ->
                f.name.startsWith("catalog_") || f.name.startsWith("browse_")
            }?.forEach { runCatching { it.delete() } }
        }
    }

    // ---- Prepared browse snapshots (v1.2.173) ----
    // One small file per profile/viewer/section. Disposable: a
    // corrupt, oversized or stale snapshot is ignored and the
    // browse list recomputes. Filenames are hashes only.

    private fun browseSnapshotPrefix(profileId: String): String =
        "browse_" + BrowseSnapshotLogic.sha256Hex(profileId).take(24) + "_"

    private fun browseSnapshotFile(
        profileId: String,
        viewerId: String,
        type: ContentType,
    ): File = File(
        context.filesDir,
        browseSnapshotPrefix(profileId) + type.name + "_" +
            BrowseSnapshotLogic.sha256Hex(viewerId).take(16) + ".json",
    )

    suspend fun loadBrowseSnapshot(
        profileId: String,
        viewerId: String,
        type: ContentType,
    ): BrowseSnapshot? = withContext(Dispatchers.IO) {
        val file = browseSnapshotFile(profileId, viewerId, type)
        if (!file.exists() ||
            file.length() > BrowseSnapshotLogic.MAX_SNAPSHOT_BYTES
        ) {
            return@withContext null
        }
        try {
            val raw = file.readText(Charsets.UTF_8)
            val decoded = BrowseSnapshotLogic.decode(raw)
            if (decoded == null) {
                // Self-heal (v1.2.381): a corrupt/checksum-
                // mismatched snapshot file is deleted so it
                // can never paint and the recompute that
                // follows writes a fresh stamped snapshot.
                runCatching { file.delete() }
                PerformanceEngine.noteCacheHeal()
                return@withContext null
            }
            decoded.let { snapshot ->
                snapshot.copy(
                    firstItems = snapshot.firstItems.map { it.plainForm() },
                )
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    suspend fun saveBrowseSnapshot(
        profileId: String,
        viewerId: String,
        snapshot: BrowseSnapshot,
    ) {
        withContext(Dispatchers.IO) {
            val target = browseSnapshotFile(profileId, viewerId, snapshot.type)
            val tmp = File(
                context.filesDir,
                target.name + "." + java.util.UUID.randomUUID() + ".tmp",
            )
            try {
                val stored = snapshot.copy(
                    firstItems = snapshot.firstItems.map { it.storedForm() },
                )
                val raw = BrowseSnapshotLogic.encode(stored)
                if (raw.toByteArray(Charsets.UTF_8).size >
                    BrowseSnapshotLogic.MAX_SNAPSHOT_BYTES
                ) {
                    return@withContext
                }
                tmp.writeText(raw, Charsets.UTF_8)
                synchronized(CATALOG_CACHE_LOCK) {
                    if (!tmp.renameTo(target)) {
                        tmp.inputStream().use { input ->
                            target.outputStream().use { output ->
                                input.copyTo(output)
                            }
                        }
                        tmp.delete()
                    }
                    trimBrowseSnapshots(keepName = target.name)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                runCatching { tmp.delete() }
                throw e
            } catch (e: Exception) {
                runCatching { tmp.delete() }
            }
        }
    }

    /** Cap snapshot files: newest 8, ~8 MB total, keepName exempt. */
    private fun trimBrowseSnapshots(keepName: String) {
        runCatching {
            val files = context.filesDir
                .listFiles { f ->
                    f.name.startsWith("browse_") && f.name.endsWith(".json")
                }
                .orEmpty()
                .sortedByDescending { it.lastModified() }
            var total = 0L
            files.forEachIndexed { index, file ->
                total += file.length()
                if (file.name != keepName &&
                    (index >= 8 || total > 8L * 1024 * 1024)
                ) {
                    runCatching { file.delete() }
                }
            }
            // Stale tmp files from interrupted writes.
            val now = System.currentTimeMillis()
            context.filesDir.listFiles { f ->
                f.name.startsWith("browse_") && f.name.endsWith(".tmp") &&
                    now - f.lastModified() > 10 * 60 * 1000L
            }?.forEach { runCatching { it.delete() } }
        }
    }

    /** Catalog-cache bytes only. Prefer [cacheBreakdown] (IO). */
    fun cacheSizeBytes(): Long =
        context.filesDir.listFiles { f -> f.name.startsWith("catalog_") }
            ?.sumOf { it.length() } ?: 0L

    /**
     * Honest cache breakdown (Batch A), measured on IO — the old
     * UI listed files during composition on the main thread and
     * reported only catalog KB while posters/trailers held far
     * more. Downloads/settings/profiles are never counted.
     */
    suspend fun cacheBreakdown(): CacheBudget.Breakdown =
        withContext(Dispatchers.IO) {
            fun dirBytes(dir: File): Long =
                if (!dir.exists()) 0L
                else dir.walkTopDown()
                    .filter { it.isFile }
                    .sumOf { it.length() }
            val catalog = context.filesDir
                .listFiles { f ->
                    f.name.startsWith("catalog_") ||
                        f.name.startsWith("browse_")
                }
                ?.sumOf { it.length() } ?: 0L
            val cacheDir = context.cacheDir
            val named = setOf(
                // Live Coil dir + the two v310/v312 orphans
                // (counted as posters until cleanup lands,
                // never double-counted as other).
                "coil3_disk_cache", "coil3_image_cache",
                "image_cache", "trailer-media", "subtitles", "updates",
                "playback-media", // PlaybackMediaCache.DIR_NAME (literal: avoids UnstableApi opt-in here)
            )
            val other = (cacheDir.listFiles()
                ?.filter { it.name !in named }
                ?.sumOf { dirBytes(it) } ?: 0L) +
                // SQLite disposable caches (ratings/cast/etc.):
                // counted so Settings storage stays honest.
                listOf(
                    "disposable_cache.db", "disposable_cache.db-wal",
                    "disposable_cache.db-shm",
                ).sumOf { name ->
                    context.getDatabasePath(name)
                        .takeIf { it.exists() }?.length() ?: 0L
                }
            CacheBudget.Breakdown(
                catalogBytes = catalog,
                posterBytes = dirBytes(
                    File(cacheDir, "coil3_disk_cache"),
                ) + dirBytes(
                    File(cacheDir, "coil3_image_cache"),
                ) + dirBytes(File(cacheDir, "image_cache")),
                trailerBytes = dirBytes(File(cacheDir, "trailer-media")),
                subtitleBytes = dirBytes(File(cacheDir, "subtitles")) +
                    dirBytes(File(cacheDir, "updates")),
                playbackBytes = dirBytes(
                    File(cacheDir, "playback-media")
                ),
                otherBytes = other,
            )
        }

    /**
     * Delete subtitle/update cache files. Poster (Coil) and
     * trailer (SimpleCache) caches are cleared through their
     * owners in AppViewModel — deleting their files underneath
     * a live cache would corrupt its index.
     */
    suspend fun clearSubtitleAndUpdateCaches() {
        withContext(Dispatchers.IO) {
            listOf("subtitles", "updates").forEach { name ->
                runCatching {
                    File(context.cacheDir, name).deleteRecursively()
                }
            }
        }
    }

    /**
     * LRU-trim catalog caches to [CacheBudget.CATALOG_TOTAL_BYTES]
     * across profiles; [keepName] (active profile) is never deleted.
     * Call only off-main (save/load already run on Dispatchers.IO).
     * Stale .tmp files from interrupted writes are cleaned too.
     */
    private fun trimCatalogCaches(keepName: String?) {
        runCatching {
            val files = context.filesDir
                .listFiles { f -> f.name.startsWith("catalog_") }
                .orEmpty()
            val now = System.currentTimeMillis()
            files.filter {
                it.name.endsWith(".tmp") && now - it.lastModified() > 10 * 60 * 1000L
            }.forEach { runCatching { it.delete() } }
            val infos = files
                .filter { it.name.endsWith(".json") }
                .map {
                    CacheBudget.CacheFileInfo(it.name, it.length(), it.lastModified())
                }
            val doomed = CacheBudget.selectFilesToTrim(
                infos, CacheBudget.CATALOG_TOTAL_BYTES, keepName,
            ).toSet()
            files.filter { it.name in doomed }
                .forEach { runCatching { it.delete() } }
        }
    }

    companion object {
        /** Audit2 #6: one serialized scope for Room mirror
         *  save/delete/clear across every Store instance. */
        private val MIRROR_SCOPE = CoroutineScope(
            SupervisorJob() +
                Dispatchers.IO.limitedParallelism(1),
        )

        /**
         * Exact disposable keys moved to the cache DataStore.
         * Pinned by unit test: no user-data key may ever join
         * this set.
         */
        val CACHE_KEY_NAMES: Set<String> = setOf(
            "cast_index", "person_photos_v4", "filmography_v1",
            "trailer_cache_v1", "channel_logos_v1",
            "imdb_ratings_v2", "tmdb_ratings_v3",
            "skip_segments_v1", "tmdb_cast_v3", "backdrop_art_v1",
            "series_detail_cache_v1", "franchise_members_v1",
        )

        /**
         * Disposable caches stored row-per-entry in SQLite
         * ([CacheDb]). Subset of [CACHE_KEY_NAMES]; cast_index
         * (list) and filmography (typed map) stay in the cache
         * DataStore. Pinned by unit test: no user-data key may
         * ever join this set.
         */
        val SQLITE_CACHE_NAMES: Set<String> = setOf(
            "person_photos_v4", "trailer_cache_v1",
            "channel_logos_v1", "imdb_ratings_v2",
            "tmdb_ratings_v3", "skip_segments_v1",
            "tmdb_cast_v3", "backdrop_art_v1",
            "series_detail_cache_v1", "franchise_members_v1",
        )

        // Process-wide SQLite cache invalidation + one-time
        // DataStore->SQLite migration guards (Store instances
        // are constructed freely, so these cannot be instance
        // state or collectors would miss each other's saves).
        private val cacheVersions =
            MutableStateFlow<Map<String, Long>>(emptyMap())
        private val sqliteMigrated = HashSet<String>()
        private val sqliteMutexes = HashMap<String, Mutex>()

        private fun sqliteMutex(name: String): Mutex =
            synchronized(sqliteMutexes) {
                sqliteMutexes.getOrPut(name) { Mutex() }
            }

        /** Audit2 #42: true while DataStore reads keep failing. */
        private val _dataStoreError = MutableStateFlow(false)
        val dataStoreError: kotlinx.coroutines.flow.StateFlow<Boolean> =
            _dataStoreError

        internal fun markDataStoreError() {
            if (!_dataStoreError.value) {
                _dataStoreError.value = true
                AppLog.w("store") { "DataStore reads failing" }
            }
        }

        internal fun clearDataStoreError() {
            if (_dataStoreError.value) _dataStoreError.value = false
        }

        // Single-catalog sanity cap; the 50 MB total budget above is
        // the real limit, this only rejects a corrupt/huge file.
        private const val MAX_CACHE_BYTES = 96L * 1024 * 1024

        // Process-wide: Store instances are constructed freely, so
        // an instance lock cannot serialize cache commit/delete.
        private val CATALOG_CACHE_LOCK = Any()

        // Process-lifetime scope for the once-only backup
        // collector + credential migration (see init). Never
        // cancelled: the backup collector is meant to observe
        // DataStore for as long as the process lives, exactly
        // once regardless of how many Store instances exist.
        private val processScope = CoroutineScope(
            SupervisorJob() + PerformanceEngine.processPool,
        )
        private val processInitStarted = AtomicBoolean(false)
    }
}

/** Streaming catalog cache codec (no whole-catalog String in memory). */
@OptIn(ExperimentalSerializationApi::class)
object CatalogCacheCodec {
    fun encode(catalog: Catalog, output: OutputStream) {
        JsonUtil.json.encodeToStream(Catalog.serializer(), catalog, output)
    }

    fun decode(input: InputStream): Catalog =
        JsonUtil.json.decodeFromStream(Catalog.serializer(), input)
}

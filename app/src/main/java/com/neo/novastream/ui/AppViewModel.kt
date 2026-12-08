package com.neo.novastream.ui

import android.app.Application
import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.neo.novastream.data.AccountInfo
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.Catalog
import com.neo.novastream.data.ContinueItem
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.Crypto
import com.neo.novastream.data.DownloadEntry
import com.neo.novastream.data.Episode
import com.neo.novastream.data.EpgProgram
import com.neo.novastream.data.FavItem
import com.neo.novastream.data.HistoryItem
import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.PlayRequest
import com.neo.novastream.data.Profile
import com.neo.novastream.data.ProfileType
import com.neo.novastream.data.SeriesDetail
import com.neo.novastream.data.Store
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.XtreamApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.util.UUID

data class UiState(
    val profiles: List<Profile> = emptyList(),
    val activeProfileId: String = "",
    val settings: AppSettings = AppSettings(),
    val catalog: Catalog? = null,
    val catalogLoading: Boolean = false,
    val catalogError: String? = null,
    val favorites: List<FavItem> = emptyList(),
    val history: List<HistoryItem> = emptyList(),
    val continueWatching: List<ContinueItem> = emptyList(),
    val downloads: List<DownloadEntry> = emptyList(),
    val adultUnlocked: Boolean = false,
    val ready: Boolean = false,
    /** O(1) favorite lookups: "TYPE_id" keys for the active profile. */
    val favoriteKeys: Set<String> = emptySet(),
    /** Precomputed off-main so Home never sorts ~48k items in composition. */
    val heroItems: List<StreamItem> = emptyList(),
    val visibleCounts: Triple<Int, Int, Int> = Triple(0, 0, 0),
    /** O(1) item lookup by "TYPE_id" (favorites/history rows). */
    val itemIndex: Map<String, StreamItem> = emptyMap(),
) {
    val activeProfile: Profile? get() = profiles.firstOrNull { it.id == activeProfileId }
}

@Serializable
private data class BackupData(
    val app: String = "NovaStream",
    val version: Int = 1,
    val profiles: List<Profile> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val favorites: List<FavItem> = emptyList(),
    val history: List<HistoryItem> = emptyList(),
)

class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val store = Store(application)
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var loadedProfileId: String = ""
    private var catalogJob: Job? = null
    private var cachedApi: Pair<String, XtreamApi>? = null

    init {
        viewModelScope.launch {
            combine(
                store.profiles,
                store.activeProfileId,
                store.settings,
                store.favorites,
                store.history,
            ) { profiles, activeId, settings, favorites, history ->
                Quint(profiles, activeId, settings, favorites, history)
            }.collect { q ->
                _state.update {
                    it.copy(
                        profiles = q.a,
                        activeProfileId = q.b,
                        settings = q.c,
                        favorites = q.d,
                        favoriteKeys = q.d.asSequence()
                            .filter { it.profileId == q.b }
                            .map { "${it.type}_${it.itemId}" }
                            .toSet(),
                        history = q.e,
                        ready = true,
                    )
                }
                val active = q.a.firstOrNull { it.id == q.b }
                if (active != null && active.id != loadedProfileId) {
                    loadedProfileId = active.id
                    loadCatalog(active, refreshAfterCache = true)
                } else if (active == null) {
                    loadedProfileId = ""
                    _state.update { it.copy(catalog = null, catalogError = null) }
                }
            }
        }
        viewModelScope.launch {
            store.continueWatching.collect { list ->
                _state.update { it.copy(continueWatching = list) }
            }
        }
        viewModelScope.launch {
            store.downloads.collect { list ->
                _state.update { it.copy(downloads = list) }
            }
        }
    }

    private data class Quint<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)

    /** One shared client (connection pool) per user-agent, not one per call. */
    private fun api(): XtreamApi {
        val ua = _state.value.settings.effectiveUserAgent()
        val cached = cachedApi
        if (cached != null && cached.first == ua) return cached.second
        return XtreamApi(ua).also { cachedApi = ua to it }
    }

    fun passwordFor(profile: Profile): String = Crypto.decrypt(profile.passwordEnc)

    // ---- Profiles ----

    suspend fun testProfile(profile: Profile, plainPassword: String): Result<AccountInfo?> {
        return try {
            when (profile.type) {
                ProfileType.XTREAM -> Result.success(api().authenticate(profile, plainPassword))
                ProfileType.M3U -> {
                    api().fetchM3u(profile.m3uUrl)
                    Result.success(null)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun saveProfile(profile: Profile, plainPassword: String?, makeActive: Boolean) {
        viewModelScope.launch {
            val toSave = if (plainPassword != null) {
                // On encryption failure keep the previously saved password
                // instead of silently wiping it.
                val encrypted = Crypto.encrypt(plainPassword)
                if (encrypted != null) profile.copy(passwordEnc = encrypted) else profile
            } else profile
            val current = _state.value.profiles.toMutableList()
            val idx = current.indexOfFirst { it.id == toSave.id }
            if (idx >= 0) current[idx] = toSave else current.add(toSave)
            store.saveProfiles(current)
            if (makeActive || _state.value.activeProfileId.isBlank()) {
                store.setActiveProfile(toSave.id)
            }
            if (toSave.id == _state.value.activeProfileId) {
                loadedProfileId = ""
                loadCatalog(toSave, refreshAfterCache = false)
            }
        }
    }

    fun newProfileId(): String = UUID.randomUUID().toString()

    fun deleteProfile(id: String) {
        viewModelScope.launch {
            val remaining = _state.value.profiles.filter { it.id != id }
            store.saveProfiles(remaining)
            store.deleteCatalogCache(id)
            if (_state.value.activeProfileId == id) {
                store.setActiveProfile(remaining.firstOrNull()?.id ?: "")
            }
        }
    }

    fun switchProfile(id: String) {
        viewModelScope.launch { store.setActiveProfile(id) }
    }

    private fun adultHiddenNow(): Boolean =
        _state.value.settings.parentalEnabled && !_state.value.adultUnlocked

    /**
     * Publish a catalog plus its derived data (hero picks, visible counts,
     * item index), computed on Dispatchers.Default. Doing this work in
     * composition over ~60k items was the main source of UI lag.
     */
    private fun publishCatalog(catalog: Catalog) {
        _state.update { it.copy(catalog = catalog, catalogError = null) }
        viewModelScope.launch {
            val hideAdult = adultHiddenNow()
            val derived = withContext(Dispatchers.Default) {
                Triple(
                    CatalogQuery.heroItems(catalog, hideAdult),
                    CatalogQuery.visibleCounts(catalog, hideAdult),
                    CatalogQuery.itemIndex(catalog),
                )
            }
            if (_state.value.catalog === catalog) {
                _state.update {
                    it.copy(
                        heroItems = derived.first,
                        visibleCounts = derived.second,
                        itemIndex = derived.third,
                    )
                }
            }
        }
    }

    /** Recompute adult-dependent derived data after PIN/settings changes. */
    private fun refreshDerived() {
        _state.value.catalog?.let { publishCatalog(it) }
    }

    // ---- Catalog ----

    fun refreshCatalog() {
        val profile = _state.value.activeProfile ?: return
        loadCatalog(profile, refreshAfterCache = false)
    }

    private fun loadCatalog(profile: Profile, refreshAfterCache: Boolean) {
        catalogJob?.cancel()
        catalogJob = viewModelScope.launch {
            val cached = store.loadCatalogCache(profile.id)
            if (cached != null && _state.value.activeProfileId == profile.id) {
                publishCatalog(cached)
            }
            _state.update { it.copy(catalogLoading = true) }
            try {
                val fresh = when (profile.type) {
                    ProfileType.XTREAM -> api().fetchCatalog(profile, passwordFor(profile))
                    ProfileType.M3U -> api().fetchM3u(profile.m3uUrl)
                }
                store.saveCatalogCache(profile.id, fresh)
                if (_state.value.activeProfileId == profile.id) {
                    _state.update { it.copy(catalogLoading = false) }
                    publishCatalog(fresh)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (_state.value.activeProfileId == profile.id) {
                    _state.update {
                        it.copy(
                            catalogLoading = false,
                            catalogError = if (it.catalog == null) {
                                e.message ?: "Could not load from server"
                            } else null,
                        )
                    }
                }
            }
        }
    }

    // ---- Detail / EPG (suspend, called from UI) ----

    suspend fun fetchVodDetail(item: StreamItem): StreamItem {
        val profile = _state.value.activeProfile ?: return item
        if (profile.type != ProfileType.XTREAM) return item
        return runCatching { api().vodInfo(profile, passwordFor(profile), item) }
            .getOrDefault(item)
    }

    suspend fun fetchSeriesDetail(item: StreamItem): Result<SeriesDetail> {
        val profile = _state.value.activeProfile
            ?: return Result.failure(Exception("No active profile"))
        return runCatching { api().seriesInfo(profile, passwordFor(profile), item) }
    }

    suspend fun fetchShortEpg(streamId: String): List<EpgProgram> {
        val profile = _state.value.activeProfile ?: return emptyList()
        if (profile.type != ProfileType.XTREAM) return emptyList()
        return runCatching { api().shortEpg(profile, passwordFor(profile), streamId) }
            .getOrDefault(emptyList())
    }

    suspend fun fetchFullEpg(streamId: String): List<EpgProgram> {
        val profile = _state.value.activeProfile ?: return emptyList()
        if (profile.type != ProfileType.XTREAM) return emptyList()
        return runCatching { api().fullEpg(profile, passwordFor(profile), streamId) }
            .getOrDefault(emptyList())
    }

    // ---- Playback URL building ----

    fun streamUrlFor(item: StreamItem): String {
        if (item.directUrl.isNotBlank()) return item.directUrl
        val profile = _state.value.activeProfile ?: return ""
        val password = passwordFor(profile)
        return when (item.type) {
            ContentType.LIVE -> XtreamApi.liveUrl(
                profile, password, item.id, _state.value.settings.streamFormat
            )
            ContentType.VOD -> XtreamApi.movieUrl(profile, password, item.id, item.ext)
            ContentType.SERIES -> ""
        }
    }

    fun playRequestFor(item: StreamItem, siblings: List<StreamItem> = emptyList()): PlayRequest {
        val resume = _state.value.continueWatching.firstOrNull {
            it.profileId == _state.value.activeProfileId &&
                it.type == item.type && it.itemId == item.id
        }?.positionMs ?: 0L
        return PlayRequest(
            title = item.name,
            url = streamUrlFor(item),
            type = item.type,
            itemId = item.id,
            icon = item.icon,
            ext = item.ext,
            directUrl = item.directUrl,
            resumePositionMs = if (item.type == ContentType.VOD) resume else 0L,
            liveSiblings = if (item.type == ContentType.LIVE) siblings else emptyList(),
        )
    }

    fun playRequestForEpisode(
        series: StreamItem,
        episode: Episode,
        episodes: List<Episode>,
    ): PlayRequest {
        val profile = _state.value.activeProfile
        val url = if (profile != null) {
            XtreamApi.episodeUrl(profile, passwordFor(profile), episode.id, episode.ext)
        } else ""
        val resume = _state.value.continueWatching.firstOrNull {
            it.profileId == _state.value.activeProfileId && it.episodeId == episode.id
        }?.positionMs ?: 0L
        return PlayRequest(
            title = "${series.name} — S${episode.season} E${episode.episodeNum} ${episode.title}",
            url = url,
            type = ContentType.SERIES,
            itemId = series.id,
            icon = episode.icon.ifBlank { series.icon },
            ext = episode.ext,
            resumePositionMs = resume,
            episodes = episodes,
            episodeIndex = episodes.indexOfFirst { it.id == episode.id },
            seriesId = series.id,
        )
    }

    fun playRequestForContinue(item: ContinueItem): PlayRequest? {
        val profile = _state.value.activeProfile ?: return null
        val password = passwordFor(profile)
        val url = when {
            item.directUrl.isNotBlank() -> item.directUrl
            item.type == ContentType.SERIES && item.episodeId.isNotBlank() ->
                XtreamApi.episodeUrl(profile, password, item.episodeId, item.ext)
            item.type == ContentType.VOD ->
                XtreamApi.movieUrl(profile, password, item.itemId, item.ext)
            else -> return null
        }
        return PlayRequest(
            title = item.title,
            url = url,
            type = item.type,
            itemId = item.itemId,
            icon = item.icon,
            ext = item.ext,
            directUrl = item.directUrl,
            resumePositionMs = item.positionMs,
            seriesId = if (item.type == ContentType.SERIES) item.itemId else "",
        )
    }

    fun catchupRequest(item: StreamItem, program: EpgProgram): PlayRequest? {
        val profile = _state.value.activeProfile ?: return null
        if (profile.type != ProfileType.XTREAM) return null
        val durationMin = ((program.end - program.start) / 60).toInt().coerceIn(1, 720)
        return PlayRequest(
            title = "${item.name} — ${program.title}",
            url = XtreamApi.timeshiftUrl(
                profile, passwordFor(profile), item.id, program.start, durationMin
            ),
            type = ContentType.LIVE,
            itemId = item.id,
            icon = item.icon,
            isCatchup = true,
        )
    }

    // ---- Favorites / history / continue ----

    fun isFavorite(item: StreamItem): Boolean =
        "${item.type}_${item.id}" in _state.value.favoriteKeys

    fun toggleFavorite(item: StreamItem) {
        viewModelScope.launch {
            val pid = _state.value.activeProfileId
            val current = _state.value.favorites.toMutableList()
            val existing = current.indexOfFirst {
                it.profileId == pid && it.type == item.type && it.itemId == item.id
            }
            if (existing >= 0) current.removeAt(existing) else current.add(
                FavItem(
                    profileId = pid, type = item.type, itemId = item.id,
                    name = item.name, icon = item.icon, ext = item.ext,
                    directUrl = item.directUrl, addedAt = System.currentTimeMillis(),
                )
            )
            store.saveFavorites(current)
        }
    }

    fun recordHistory(request: PlayRequest) {
        viewModelScope.launch {
            val pid = _state.value.activeProfileId
            val entry = HistoryItem(
                profileId = pid, type = request.type, itemId = request.itemId,
                name = request.title, icon = request.icon, ext = request.ext,
                directUrl = request.directUrl, watchedAt = System.currentTimeMillis(),
            )
            val updated = (listOf(entry) + _state.value.history.filterNot {
                it.profileId == pid && it.type == entry.type &&
                    it.itemId == entry.itemId && it.name == entry.name
            }).take(100)
            store.saveHistory(updated)
        }
    }

    fun saveContinue(request: PlayRequest, episodeId: String, positionMs: Long, durationMs: Long) {
        if (request.type == ContentType.LIVE && !request.isCatchup) return
        if (durationMs <= 0) return
        viewModelScope.launch {
            val pid = _state.value.activeProfileId
            val key = "${request.type}_${request.itemId}_$episodeId"
            val current = _state.value.continueWatching.toMutableList()
            current.removeAll { it.profileId == pid && it.key == key }
            // Finished (or barely started) items drop off the row.
            val fraction = positionMs.toFloat() / durationMs.toFloat()
            if (fraction in 0.02f..0.95f) {
                current.add(
                    0,
                    ContinueItem(
                        profileId = pid, key = key, title = request.title,
                        icon = request.icon, type = request.type,
                        itemId = request.itemId, episodeId = episodeId,
                        ext = request.ext, directUrl = request.directUrl,
                        positionMs = positionMs, durationMs = durationMs,
                        updatedAt = System.currentTimeMillis(),
                    )
                )
            }
            store.saveContinue(current.take(50))
        }
    }

    fun removeContinue(item: ContinueItem) {
        viewModelScope.launch {
            store.saveContinue(_state.value.continueWatching.filterNot { it.key == item.key })
        }
    }

    // ---- Downloads ----

    fun download(request: PlayRequest): Boolean {
        val url = request.url
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) {
            return false
        }
        if (url.contains(".m3u8", ignoreCase = true)) return false // playlist, not a file
        val context = getApplication<Application>()
        val ext = XtreamApi.safeExt(request.ext)
        val safeTitle = request.title.replace(Regex("[\\/:*?\"<>|]"), "").trim()
            .take(80).ifBlank { "NovaStream download" }
        val fileName = "$safeTitle.$ext"
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val dmRequest = DownloadManager.Request(Uri.parse(request.url))
            .setTitle(request.title)
            .setDescription("NovaStream download")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_MOVIES, fileName)
            .addRequestHeader("User-Agent", _state.value.settings.effectiveUserAgent())
        val id = runCatching { dm.enqueue(dmRequest) }.getOrElse { return false }
        viewModelScope.launch {
            store.saveDownloads(
                (listOf(DownloadEntry(id, request.title, fileName, System.currentTimeMillis())) +
                    _state.value.downloads).take(100)
            )
        }
        return true
    }

    fun removeDownload(entry: DownloadEntry) {
        val context = getApplication<Application>()
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        runCatching { dm.remove(entry.downloadId) }
        viewModelScope.launch {
            store.saveDownloads(_state.value.downloads.filterNot { it.downloadId == entry.downloadId })
        }
    }

    // ---- Settings / parental ----

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            val before = _state.value.settings.parentalEnabled
            val next = transform(_state.value.settings)
            store.saveSettings(next)
            if (next.parentalEnabled != before) refreshDerived()
        }
    }

    fun setParentalPin(pin: String) {
        updateSettings {
            it.copy(parentalEnabled = true, parentalPinHash = Crypto.sha256("novastream:$pin"))
        }
        _state.update { it.copy(adultUnlocked = false) }
        refreshDerived()
    }

    fun disableParental() {
        updateSettings { it.copy(parentalEnabled = false, parentalPinHash = "") }
        _state.update { it.copy(adultUnlocked = false) }
        // Settings save is async; recompute once it lands via updateSettings hook.
    }

    fun tryUnlockAdult(pin: String): Boolean {
        val ok = Crypto.sha256("novastream:$pin") == _state.value.settings.parentalPinHash
        if (ok) {
            _state.update { it.copy(adultUnlocked = true) }
            refreshDerived()
        }
        return ok
    }

    fun lockAdult() {
        _state.update { it.copy(adultUnlocked = false) }
        refreshDerived()
    }

    fun clearCache() {
        store.clearCatalogCaches()
        _state.update { it.copy(catalog = null) }
        refreshCatalog()
    }

    fun cacheSizeBytes(): Long = store.cacheSizeBytes()

    fun clearHistory() {
        viewModelScope.launch { store.saveHistory(emptyList()) }
    }

    fun clearFavorites() {
        viewModelScope.launch { store.saveFavorites(emptyList()) }
    }

    fun clearContinue() {
        viewModelScope.launch { store.saveContinue(emptyList()) }
    }

    // ---- Backup (passwords are NEVER exported) ----

    /** Strip credential query params / userinfo from URLs before export. */
    private fun redactUrl(url: String): String {
        if (url.isBlank()) return url
        var out = url.replace(Regex("(?i)([?&](username|password|token)=)[^&]*"), "$1REDACTED")
        out = out.replace(Regex("^(https?://)[^/@]+@"), "$1")
        return out
    }

    fun exportBackup(): String {
        val s = _state.value
        val backup = BackupData(
            profiles = s.profiles.map {
                it.copy(passwordEnc = "", m3uUrl = redactUrl(it.m3uUrl))
            },
            settings = s.settings.copy(parentalPinHash = "", parentalEnabled = false),
            favorites = s.favorites.map { it.copy(directUrl = redactUrl(it.directUrl)) },
            history = s.history.map { it.copy(directUrl = redactUrl(it.directUrl)) },
        )
        return JsonUtil.json.encodeToString(BackupData.serializer(), backup)
    }

    fun importBackup(text: String): Result<Int> {
        return try {
            val backup = JsonUtil.json.decodeFromString(BackupData.serializer(), text)
            viewModelScope.launch {
                val existing = _state.value.profiles.toMutableList()
                var added = 0
                for (p in backup.profiles) {
                    // Never trust imported IDs (cache paths, collisions).
                    val safeId = runCatching { UUID.fromString(p.id).toString() }
                        .getOrElse { UUID.randomUUID().toString() }
                    if (existing.none { it.id == safeId }) {
                        existing.add(p.copy(id = safeId, passwordEnc = ""))
                        added++
                    }
                }
                store.saveProfiles(existing)
                store.saveSettings(
                    backup.settings.copy(
                        parentalPinHash = _state.value.settings.parentalPinHash,
                        parentalEnabled = _state.value.settings.parentalEnabled,
                    )
                )
                if (backup.favorites.isNotEmpty()) {
                    store.saveFavorites(
                        (_state.value.favorites + backup.favorites)
                            .distinctBy { Triple(it.profileId, it.type, it.itemId) }
                    )
                }
                if (backup.history.isNotEmpty()) {
                    store.saveHistory(
                        (_state.value.history + backup.history)
                            .distinctBy { Triple(it.profileId, it.type, it.itemId) }
                            .take(100)
                    )
                }
            }
            Result.success(backup.profiles.size)
        } catch (e: Exception) {
            Result.failure(Exception("That file is not a NovaStream backup"))
        }
    }
}

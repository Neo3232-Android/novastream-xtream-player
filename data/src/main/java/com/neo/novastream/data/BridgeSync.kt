package com.neo.novastream.data

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.net.URI

/**
 * Mapping between Streamora's local rows and Bridge records.
 *
 * Safety boundary: direct stream URLs, SAF storage URIs, profile
 * credentials, PIN hashes/locks, the download-folder grant and the
 * custom user-agent never enter a Bridge record. Poster/icon URLs are
 * kept only when they are plain http(s) URLs with no userinfo, query
 * or fragment and no stream-file extension.
 *
 * Identity boundary: local profile/viewer UUIDs differ per device, so
 * records are scoped by a hash of profile type+name and viewer
 * name+maturity. On apply, rows are remapped to the matching local
 * profile/viewer (falling back to the active profile/default viewer),
 * preserving local-only fields such as directUrl. Downloads are
 * entirely local and never enter Bridge sync (v1.2.191).
 */
object BridgeSync {

    data class Snapshot(
        val profiles: List<Profile>,
        val viewers: List<ViewerProfile>,
        val activeProfileId: String,
        val favorites: List<FavItem>,
        val history: List<HistoryItem>,
        val continueWatching: List<ContinueItem>,
        val downloads: List<DownloadEntry>,
        val globalSettings: AppSettings,
        val deviceId: String,
        val deviceName: String,
    )

    data class PreparedLocal(
        val state: BridgeState,
        val representedIds: Map<String, List<String>>,
        val fingerprint: String,
    )

    data class Applied(
        val favorites: List<FavItem>,
        val history: List<HistoryItem>,
        val continueWatching: List<ContinueItem>,
        val downloads: List<DownloadEntry>,
        val globalSettings: AppSettings,
        val viewers: List<ViewerProfile>,
        val profiles: List<Profile> = emptyList(),
        val representedIds: Map<String, List<String>>,
        val deviceNames: List<String>,
    )

    // Security/device-local fields, plus the per-viewer subset
    // (accent, subtitles, My List, followed actors...): the subset
    // syncs in viewer records, so the global record must neither
    // carry its photo URLs/pinned profile ids nor overwrite it
    // with stripped defaults on apply.
    private val excludedGlobalSettings = SettingsRegistry.excludedFromGlobalSync

    // ------------------------------------------------------------ scopes

    private fun normalizedName(value: String): String =
        value.trim().lowercase().replace(Regex("\\s+"), " ")

    /** Legacy name scope (pre-UUID records / old devices). */
    fun profileLegacyScope(profile: Profile): String =
        BridgeCrypto.sha256Hex(
            "profile|${profile.type.name}|${normalizedName(profile.name)}",
        ).take(24)

    /** Stable scope: UUID when assigned (rename-proof), else legacy. */
    fun profileScope(profile: Profile): String =
        if (profile.syncId.isNotBlank()) {
            BridgeCrypto.sha256Hex("profile-uuid|${profile.syncId}").take(24)
        } else {
            profileLegacyScope(profile)
        }

    /** Fill missing sync UUIDs. Pure; caller persists the result. */
    fun ensureSyncIds(
        profiles: List<Profile>,
        viewers: List<ViewerProfile>,
        newId: () -> String,
    ): Pair<List<Profile>, List<ViewerProfile>> =
        profiles.map {
            if (it.syncId.isBlank()) it.copy(syncId = newId()) else it
        } to viewers.map {
            if (it.syncId.isBlank()) it.copy(syncId = newId()) else it
        }

    /** Convergent adoption: both devices adopt the smaller UUID,
     *  so independently-created identities merge to one scope. */
    fun adoptSyncId(local: String, remote: String): String = when {
        remote.isBlank() -> local
        local.isBlank() -> remote
        else -> minOf(local, remote)
    }

    private fun profileScopeFor(
        snapshot: Snapshot,
        profileId: String,
    ): Pair<String, Profile?> {
        val profile = snapshot.profiles.firstOrNull { it.id == profileId }
        return if (profile != null) {
            profileScope(profile) to profile
        } else {
            BridgeCrypto.sha256Hex("profile-id|$profileId").take(24) to null
        }
    }

    fun viewerLegacyScope(profileScope: String, viewer: ViewerProfile): String =
        BridgeCrypto.sha256Hex(
            "viewer|$profileScope|${normalizedName(viewer.name)}|${viewer.maturity.name}",
        ).take(24)

    fun viewerScope(profileScope: String, viewer: ViewerProfile): String =
        if (viewer.syncId.isNotBlank()) {
            BridgeCrypto.sha256Hex("viewer-uuid|${viewer.syncId}").take(24)
        } else {
            viewerLegacyScope(profileScope, viewer)
        }

    private fun viewerFor(
        snapshot: Snapshot,
        profileId: String,
        viewerId: String,
    ): ViewerProfile? {
        val siblings = ViewerProfiles.forServer(snapshot.viewers, profileId)
        return siblings.firstOrNull { it.id == viewerId }
            ?: siblings.firstOrNull { it.isDefault }
            ?: siblings.firstOrNull()
    }

    private fun rowScopes(
        snapshot: Snapshot,
        profileId: String,
        viewerId: String,
    ): Triple<String, String, ViewerProfile?> {
        val (pScope, _) = profileScopeFor(snapshot, profileId)
        val viewer = viewerFor(snapshot, profileId, viewerId)
        val vScope = viewer?.let { viewerScope(pScope, it) }
            ?: BridgeCrypto.sha256Hex("viewer|$pScope|main|ADULT").take(24)
        return Triple(pScope, vScope, viewer)
    }

    // ------------------------------------------------------------ helpers

    private fun JsonObject.str(key: String): String =
        this[key]?.jsonPrimitive?.contentOrNull.orEmpty()

    private fun JsonObject.long(key: String): Long =
        this[key]?.jsonPrimitive?.longOrNull ?: 0L

    private fun JsonObject.int(key: String): Int = long(key).toInt()

    private fun JsonObject.bool(key: String): Boolean =
        this[key]?.jsonPrimitive?.booleanOrNull ?: false

    private fun JsonObject.stringList(key: String): List<String> =
        (this[key] as? JsonArray)?.mapNotNull {
            it.jsonPrimitive.contentOrNull
        } ?: emptyList()

    fun sanitizeArtUrl(value: String): String {
        if (value.isBlank()) return ""
        val uri = runCatching { URI(value.trim()) }.getOrNull() ?: return ""
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return ""
        if (uri.host.isNullOrBlank() || uri.userInfo != null) return ""
        val path = uri.path.orEmpty()
        if (Regex("\\.(m3u8?|ts|mp4|mkv)$", RegexOption.IGNORE_CASE)
                .containsMatchIn(path)
        ) {
            return ""
        }
        return runCatching {
            URI(scheme, null, uri.host, uri.port, path, null, null).toString()
        }.getOrDefault("")
    }

    private fun record(
        id: String,
        updatedAtMs: Long,
        deviceId: String,
        data: JsonObject,
        deleted: Boolean = false,
    ): BridgeRecord = BridgeRecord(
        id = id,
        updatedAt = BridgeCrypto.timestamp(updatedAtMs),
        deviceId = deviceId,
        deleted = deleted,
        data = data,
    )

    /**
     * Timestamp for a locally generated record. A data change since
     * the last merged shadow must win, so it is stamped now; an
     * unchanged record keeps its shadow/event timestamp so merely
     * opening the app never overwrites another device's newer edit.
     */
    private fun localTimestamp(
        shadow: BridgeRecord?,
        data: JsonObject,
        eventMs: Long,
        nowMs: Long,
        preferRemoteFirst: Boolean,
    ): Long = when {
        shadow != null && shadow.data == data && !shadow.deleted ->
            BridgeCrypto.timestampMs(shadow.updatedAt)
        shadow != null -> maxOf(nowMs, eventMs)
        preferRemoteFirst && eventMs <= 0L -> 0L
        eventMs > 0L -> eventMs
        else -> nowMs
    }

    private fun titleHash(title: String): String =
        BridgeCrypto.sha256Hex(normalizedName(title)).take(16)

    // ------------------------------------------------------------ ids

    private fun favoriteId(pScope: String, vScope: String, row: FavItem) =
        "fav:$pScope:$vScope:${row.type.name}:${row.itemId}"

    private fun historyId(pScope: String, vScope: String, row: HistoryItem) =
        "hist:$pScope:$vScope:${row.type.name}:${row.itemId}:${titleHash(row.name)}"

    private fun progressId(pScope: String, vScope: String, row: ContinueItem) =
        "prog:$pScope:$vScope:${row.key}"


    // ------------------------------------------------------------ settings

    private fun sanitizeFollowedActors(values: List<String>): List<String> =
        values.map { value ->
            value.split("|").take(2).joinToString("|")
        }.filter { it.isNotBlank() }.take(200)

    /** Dismissed Live Now keys travel without the local
     *  profile id (ids differ per device), like pinned keys;
     *  the receiving device re-scopes them to its profile. */
    private fun sanitizeDismissedKeys(values: List<String>): List<String> =
        values.map { value ->
            value.substringAfter("|", value)
        }.filter { it.startsWith("LIVE_") && it.length > 5 }
            .distinct().take(200)

    private fun sanitizePinnedKeys(values: List<String>): List<String> =
        values.map { value ->
            value.substringAfterLast("|", value)
        }.filter { it.isNotBlank() }.distinct().take(500)

    fun safeGlobalSettings(settings: AppSettings): JsonObject {
        val encoded = BridgeCrypto.json.encodeToJsonElement(
            AppSettings.serializer(), settings,
        ).jsonObject
        return JsonObject(encoded.filterKeys { it !in excludedGlobalSettings })
    }

    fun safeViewerSettings(settings: ViewerSettings): JsonObject {
        val encoded = BridgeCrypto.json.encodeToJsonElement(
            ViewerSettings.serializer(), settings,
        ).jsonObject.toMutableMap()
        encoded["followedActors"] = JsonArray(
            sanitizeFollowedActors(settings.followedActors).map(::JsonPrimitive),
        )
        encoded["myListPinnedKeys"] = JsonArray(
            sanitizePinnedKeys(settings.myListPinnedKeys).map(::JsonPrimitive),
        )
        encoded["liveNowDismissedKeys"] = JsonArray(
            sanitizeDismissedKeys(settings.liveNowDismissedKeys)
                .map(::JsonPrimitive),
        )
        return JsonObject(encoded)
    }

    private fun applyGlobalSettings(
        current: AppSettings,
        data: JsonObject,
    ): AppSettings {
        if (data.isEmpty()) return current
        val merged = BridgeCrypto.json.encodeToJsonElement(
            AppSettings.serializer(), current,
        ).jsonObject.toMutableMap()
        data.forEach { (key, value) ->
            if (key !in excludedGlobalSettings && key in merged) {
                merged[key] = value
            }
        }
        val decoded = runCatching {
            BridgeCrypto.json.decodeFromJsonElement(
                AppSettings.serializer(), JsonObject(merged),
            )
        }.getOrDefault(current)
        // Device-local/security fields always stay exactly as they are.
        return decoded.copy(
            parentalEnabled = current.parentalEnabled,
            parentalPinHash = current.parentalPinHash,
            parentalPinFailCount = current.parentalPinFailCount,
            parentalPinLockUntilMs = current.parentalPinLockUntilMs,
            kidsMode = current.kidsMode,
            appLockEnabled = current.appLockEnabled,
            appLockPinHash = current.appLockPinHash,
            appLockPinFailCount = current.appLockPinFailCount,
            appLockPinLockUntilMs = current.appLockPinLockUntilMs,
            downloadFolderUri = current.downloadFolderUri,
            downloadFolderName = current.downloadFolderName,
            userAgentCustom = current.userAgentCustom,
            accent = current.accent,
            gridColumns = current.gridColumns,
            startSection = current.startSection,
            autoNextEpisode = current.autoNextEpisode,
            subtitleSizeSp = current.subtitleSizeSp,
            subtitleColor = current.subtitleColor,
            subtitleBackground = current.subtitleBackground,
            subtitleBold = current.subtitleBold,
            subtitleOutline = current.subtitleOutline,
            preferredAudioLanguage = current.preferredAudioLanguage,
            preferredSubtitleLanguage = current.preferredSubtitleLanguage,
            myListSort = current.myListSort,
            myListFilter = current.myListFilter,
            myListPinnedKeys = current.myListPinnedKeys,
            homeHiddenRows = current.homeHiddenRows,
            liveNowDismissedKeys = current.liveNowDismissedKeys,
            homeRowOrder = current.homeRowOrder,
            followedActors = current.followedActors,
            fontScale = decoded.fontScale.coerceIn(0.85f, 1.6f),
            skipIntroSeconds = decoded.skipIntroSeconds.coerceIn(10, 180),
            downloadScheduleStartHour =
                decoded.downloadScheduleStartHour.coerceIn(0, 23),
            downloadScheduleEndHour =
                decoded.downloadScheduleEndHour.coerceIn(0, 23),
            downloadSpeedLimitKbps =
                decoded.downloadSpeedLimitKbps.coerceAtLeast(0),
        )
    }

    private fun applyViewerSettings(
        current: ViewerSettings,
        data: JsonObject,
        profileId: String,
    ): ViewerSettings {
        if (data.isEmpty()) return current
        val merged = BridgeCrypto.json.encodeToJsonElement(
            ViewerSettings.serializer(), current,
        ).jsonObject.toMutableMap()
        data.forEach { (key, value) ->
            if (key in merged) merged[key] = value
        }
        val decoded = runCatching {
            BridgeCrypto.json.decodeFromJsonElement(
                ViewerSettings.serializer(), JsonObject(merged),
            )
        }.getOrDefault(current)
        val localPhotos = current.followedActors.associate { value ->
            val parts = value.split("|")
            parts.firstOrNull().orEmpty() to parts.getOrNull(2).orEmpty()
        }
        return decoded.copy(
            gridColumns = decoded.gridColumns.coerceIn(2, 6),
            subtitleSizeSp = decoded.subtitleSizeSp.coerceIn(12, 32),
            myListPinnedKeys = sanitizePinnedKeys(decoded.myListPinnedKeys)
                .map { key ->
                    if (profileId.isBlank() || "|" in key) key
                    else "$profileId|$key"
                },
            followedActors = sanitizeFollowedActors(decoded.followedActors)
                .map { value ->
                    val photo = localPhotos[value.substringBefore("|")]
                        .orEmpty()
                    if (photo.isBlank()) value else "$value|$photo"
                },
            homeHiddenRows = decoded.homeHiddenRows.take(50),
            liveNowDismissedKeys = sanitizeDismissedKeys(
                decoded.liveNowDismissedKeys,
            ).map { key ->
                if (profileId.isBlank() || "|" in key) key
                else "$profileId|$key"
            },
            homeRowOrder = decoded.homeRowOrder.take(50),
        )
    }

    // ------------------------------------------------------------ prepare

    fun prepareLocal(
        snapshot: Snapshot,
        local: BridgeLocalState,
        nowMs: Long,
    ): PreparedLocal {
        val shadow = local.shadow.normalized()
        val represented = mutableMapOf<String, MutableList<String>>()
        fun mark(collection: String, id: String) {
            represented.getOrPut(collection) { mutableListOf() }.add(id)
        }

        fun preserved(collection: String): MutableMap<String, BridgeRecord> {
            val lastLocal = local.lastLocalIds[collection].orEmpty().toSet()
            return shadow.collection(collection)
                .filterKeys { it !in lastLocal }
                .toMutableMap()
        }

        // Favorites
        val favorites = preserved("favorites")
        snapshot.favorites.forEach { row ->
            val (pScope, vScope, viewer) =
                rowScopes(snapshot, row.profileId, row.viewerId)
            val profile = snapshot.profiles.firstOrNull { it.id == row.profileId }
            val id = favoriteId(pScope, vScope, row)
            val data = buildJsonObject {
                put("profileScope", pScope)
                put("profileName", profile?.name.orEmpty())
                put("profileType", profile?.type?.name.orEmpty())
                put("viewerScope", vScope)
                put("viewerName", viewer?.name ?: "Main")
                put("viewerMaturity", viewer?.maturity?.name ?: "ADULT")
                put("profileSyncId", profile?.syncId.orEmpty())
                put("viewerSyncId", viewer?.syncId.orEmpty())
                put(
                    "profileLegacyScope",
                    profile?.let { profileLegacyScope(it) }.orEmpty(),
                )
                put("type", row.type.name)
                put("itemId", row.itemId)
                put("name", row.name)
                put("icon", sanitizeArtUrl(row.icon))
                put("ext", row.ext)
                put("categoryId", row.categoryId)
                put("isAdult", row.isAdult)
                put("canonicalId", row.canonicalId)
                put("releaseYear", row.releaseYear)
                put("addedAt", row.addedAt)
            }
            favorites[id] = record(
                id,
                localTimestamp(
                    shadow.favorites[id], data, row.addedAt, nowMs,
                    local.preferRemoteOnFirstSync,
                ),
                snapshot.deviceId, data,
            )
            mark("favorites", id)
        }

        // History
        val history = preserved("history")
        snapshot.history.forEach { row ->
            val (pScope, vScope, viewer) =
                rowScopes(snapshot, row.profileId, row.viewerId)
            val profile = snapshot.profiles.firstOrNull { it.id == row.profileId }
            val id = historyId(pScope, vScope, row)
            val data = buildJsonObject {
                put("profileScope", pScope)
                put("profileName", profile?.name.orEmpty())
                put("profileType", profile?.type?.name.orEmpty())
                put("viewerScope", vScope)
                put("viewerName", viewer?.name ?: "Main")
                put("viewerMaturity", viewer?.maturity?.name ?: "ADULT")
                put("profileSyncId", profile?.syncId.orEmpty())
                put("viewerSyncId", viewer?.syncId.orEmpty())
                put(
                    "profileLegacyScope",
                    profile?.let { profileLegacyScope(it) }.orEmpty(),
                )
                put("type", row.type.name)
                put("itemId", row.itemId)
                put("name", row.name)
                put("icon", sanitizeArtUrl(row.icon))
                put("ext", row.ext)
                put("watchedAt", row.watchedAt)
                row.finished?.let { put("finished", it) }
                put("positionMs", row.positionMs)
                put("durationMs", row.durationMs)
                put("categoryId", row.categoryId)
                put("isAdult", row.isAdult)
                put("canonicalId", row.canonicalId)
                put("releaseYear", row.releaseYear)
            }
            history[id] = record(
                id,
                localTimestamp(
                    shadow.history[id], data, row.watchedAt, nowMs,
                    local.preferRemoteOnFirstSync,
                ),
                snapshot.deviceId, data,
            )
            mark("history", id)
        }

        // Continue / resume
        val progress = preserved("progress")
        snapshot.continueWatching.forEach { row ->
            val (pScope, vScope, viewer) =
                rowScopes(snapshot, row.profileId, row.viewerId)
            val profile = snapshot.profiles.firstOrNull { it.id == row.profileId }
            val id = progressId(pScope, vScope, row)
            val data = buildJsonObject {
                put("profileScope", pScope)
                put("profileName", profile?.name.orEmpty())
                put("profileType", profile?.type?.name.orEmpty())
                put("viewerScope", vScope)
                put("viewerName", viewer?.name ?: "Main")
                put("viewerMaturity", viewer?.maturity?.name ?: "ADULT")
                put("profileSyncId", profile?.syncId.orEmpty())
                put("viewerSyncId", viewer?.syncId.orEmpty())
                put(
                    "profileLegacyScope",
                    profile?.let { profileLegacyScope(it) }.orEmpty(),
                )
                put("key", row.key)
                put("title", row.title)
                put("icon", sanitizeArtUrl(row.icon))
                put("type", row.type.name)
                put("itemId", row.itemId)
                put("episodeId", row.episodeId)
                put("ext", row.ext)
                put("positionMs", row.positionMs)
                put("durationMs", row.durationMs)
                // Reference-client Continue helper fields.
                put("positionSec", row.positionMs / 1000)
                put("durationSec", row.durationMs / 1000)
                put(
                    "completed",
                    row.durationMs > 0 &&
                        row.positionMs.toDouble() / row.durationMs > 0.95,
                )
                put("updatedAtMs", row.updatedAt)
                put("categoryId", row.categoryId)
                put("isAdult", row.isAdult)
                put("canonicalId", row.canonicalId)
                put("releaseYear", row.releaseYear)
            }
            progress[id] = record(
                id,
                localTimestamp(
                    shadow.progress[id], data, row.updatedAt, nowMs,
                    local.preferRemoteOnFirstSync,
                ),
                snapshot.deviceId, data,
            )
            mark("progress", id)
        }

        // Settings + devices (devices live in settings so reference
        // clients preserve them instead of dropping an unknown
        // collection).
        val settings = preserved("settings")
        val globalData = buildJsonObject {
            put("kind", "global")
            put("values", safeGlobalSettings(snapshot.globalSettings))
        }
        settings["global"] = record(
            "global",
            localTimestamp(
                shadow.settings["global"], globalData, 0L, nowMs,
                local.preferRemoteOnFirstSync,
            ),
            snapshot.deviceId, globalData,
        )
        mark("settings", "global")
        // Per-group records: editing appearance on one device and
        // playback on another both survive (no whole-record clobber).
        val safeGlobal = safeGlobalSettings(snapshot.globalSettings)
        SettingsRegistry.groupNames.forEach { group ->
            val values = JsonObject(
                safeGlobal.filterKeys {
                    SettingsRegistry.groupOf(it) == group
                },
            )
            val id = "global:$group"
            val data = buildJsonObject {
                put("kind", "global-group")
                put("group", group)
                put("values", values)
            }
            settings[id] = record(
                id,
                localTimestamp(
                    shadow.settings[id], data, 0L, nowMs,
                    local.preferRemoteOnFirstSync,
                ),
                snapshot.deviceId, data,
            )
            mark("settings", id)
        }

        snapshot.viewers.forEach { viewer ->
            val profile = snapshot.profiles
                .firstOrNull { it.id == viewer.serverProfileId } ?: return@forEach
            val pScope = profileScope(profile)
            val vScope = viewerScope(pScope, viewer)
            val id = "viewer:$vScope"
            val data = buildJsonObject {
                put("kind", "viewer")
                put("profileScope", pScope)
                put("profileName", profile.name)
                put("profileType", profile.type.name)
                put("viewerScope", vScope)
                put("viewerName", viewer.name)
                put("viewerMaturity", viewer.maturity.name)
                put("profileSyncId", profile.syncId)
                put("viewerSyncId", viewer.syncId)
                put("profileLegacyScope", profileLegacyScope(profile))
                put("values", safeViewerSettings(viewer.settings))
            }
            settings[id] = record(
                id,
                localTimestamp(
                    shadow.settings[id], data, 0L, nowMs,
                    local.preferRemoteOnFirstSync,
                ),
                snapshot.deviceId, data,
            )
            mark("settings", id)
        }

        val deviceRecordId = "device:${snapshot.deviceId}"
        val previousDevice = shadow.settings[deviceRecordId]
        val previousLastSeen = previousDevice?.data?.long("lastSeenAtMs") ?: 0L
        // Device presence must not make every sync look changed:
        // rewriting lastSeen/updatedAt on each prepare made the
        // post-sync merged state always differ from the vault,
        // which scheduled another sync forever (Syncing/Just now
        // loop, v1.2.192). Reuse the shadow record until the name
        // changes or it is a day old.
        val deviceUnchanged = previousDevice != null &&
            !previousDevice.deleted &&
            previousDevice.data.str("name") == snapshot.deviceName &&
            previousDevice.data.str("platform") == "Android" &&
            nowMs - previousLastSeen in 0 until 86_400_000L
        if (deviceUnchanged) {
            settings[deviceRecordId] = previousDevice
        } else {
            val deviceData = buildJsonObject {
                put("kind", "device")
                put("deviceId", snapshot.deviceId)
                put("name", snapshot.deviceName)
                put("platform", "Android")
                put("lastSeenAtMs", nowMs)
            }
            settings[deviceRecordId] = record(
                deviceRecordId, nowMs, snapshot.deviceId, deviceData,
            )
        }
        mark("settings", deviceRecordId)

        // Explicit deletions: represented after the last sync, absent
        // now. First sync has no lastLocalIds, so joining a vault can
        // never tombstone records this device simply had not seen.
        val collections = mutableMapOf(
            "favorites" to favorites,
            "progress" to progress,
            "history" to history,
            "settings" to settings,
        )
        collections.forEach { (collection, records) ->
            val nowRepresented = represented[collection].orEmpty().toSet()
            local.lastLocalIds[collection].orEmpty()
                .filter { it !in nowRepresented }
                .forEach { id ->
                    val previous = shadow.collection(collection)[id]
                    records[id] = record(
                        id = id,
                        updatedAtMs = nowMs,
                        deviceId = snapshot.deviceId,
                        data = previous?.data ?: JsonObject(emptyMap()),
                        deleted = true,
                    )
                }
        }

        val state = normalize(
            BridgeState(
                favorites = favorites,
                progress = progress,
                history = history,
                settings = settings,
            ),
            nowMs,
            snapshot.deviceId,
        )
        BridgeCrypto.assertClean(
            BridgeCrypto.json.encodeToJsonElement(BridgeState.serializer(), state),
        )
        return PreparedLocal(
            state = state,
            representedIds = represented.mapValues { it.value.distinct() },
            fingerprint = fingerprint(snapshot),
        )
    }

    /**
     * Keep the vault inside the same caps the app enforces locally,
     * so an applied remote list cannot bounce back as deletions on
     * the next sync. Excess/older-episode records become tombstones.
     */
    fun normalize(
        state: BridgeState,
        nowMs: Long,
        deviceId: String,
    ): BridgeState {
        fun scopeOf(record: BridgeRecord): String =
            "${record.data.str("profileScope")}|${record.data.str("viewerScope")}"

        fun cap(
            records: Map<String, BridgeRecord>,
            limit: Int,
            groupKey: (BridgeRecord) -> String,
        ): Map<String, BridgeRecord> {
            val out = records.toMutableMap()
            records.values.filter { !it.deleted }
                .groupBy(groupKey)
                .values.forEach { group ->
                    group.sortedByDescending {
                        BridgeCrypto.timestampMs(it.updatedAt)
                    }.drop(limit).forEach { excess ->
                        out[excess.id] = excess.copy(
                            updatedAt = BridgeCrypto.timestamp(
                                maxOf(
                                    nowMs,
                                    BridgeCrypto.timestampMs(excess.updatedAt) + 1,
                                ),
                            ),
                            deviceId = deviceId,
                            deleted = true,
                        )
                    }
                }
            return out
        }

        val history = cap(state.history, 100) { scopeOf(it) }
        var progress = cap(state.progress, 50) { scopeOf(it) }
        // One Continue card per series per viewer: newest episode wins.
        progress = cap(progress, 1) { record ->
            if (record.data.str("type") == ContentType.SERIES.name &&
                record.data.str("itemId").isNotBlank()
            ) {
                "${scopeOf(record)}|series|${record.data.str("itemId")}"
            } else {
                "${scopeOf(record)}|row|${record.id}"
            }
        }
        // Tombstone compaction: deletions older than 180 days (or
        // beyond the newest 2000 per collection) are dropped so the
        // vault cannot grow forever. Recent tombstones stay, so a
        // device offline for months still learns the deletion.
        fun compact(
            records: Map<String, BridgeRecord>,
        ): Map<String, BridgeRecord> {
            val cutoff = nowMs - 180L * 86_400_000L
            val tombstones = records.values.filter { it.deleted }
                .sortedByDescending { BridgeCrypto.timestampMs(it.updatedAt) }
            val keep = tombstones
                .filter { BridgeCrypto.timestampMs(it.updatedAt) >= cutoff }
                .take(2000).map { it.id }.toSet()
            return records.filterValues { !it.deleted || it.id in keep }
        }
        return BridgeState(
            favorites = compact(state.favorites),
            progress = compact(progress),
            history = compact(history),
            settings = compact(state.settings),
        ).normalized()
    }

    /**
     * True when [merged] carries a real content change the vault
     * ([vault]) does not have yet. Device-presence records are
     * ignored: they are bookkeeping, and treating a fresh
     * lastSeen timestamp as a change self-triggered an endless
     * sync loop. Normalization tombstones still count.
     */
    fun hasMeaningfulDifference(
        merged: BridgeState,
        vault: BridgeState,
    ): Boolean {
        fun withoutDevices(state: BridgeState): BridgeState =
            state.copy(
                settings = state.settings.filterValues {
                    it.data.str("kind") != "device"
                },
            )
        return withoutDevices(merged.normalized()) !=
            withoutDevices(vault.normalized())
    }

    fun fingerprint(snapshot: Snapshot): String {
        // Canonical local-content fingerprint: no timestamps, device
        // record or shadow state, so applying a merged result does
        // not immediately retrigger sync, while any real local edit
        // (including a deletion) does.
        val canonical = buildJsonObject {
            put("favorites", JsonArray(snapshot.favorites.map { row ->
                buildJsonObject {
                    put("profileId", row.profileId)
                    put("viewerId", row.viewerId)
                    put("type", row.type.name)
                    put("itemId", row.itemId)
                    put("name", row.name)
                    put("icon", sanitizeArtUrl(row.icon))
                    put("ext", row.ext)
                    put("categoryId", row.categoryId)
                    put("isAdult", row.isAdult)
                    put("canonicalId", row.canonicalId)
                    put("releaseYear", row.releaseYear)
                    put("addedAt", row.addedAt)
                }
            }.sortedBy { it.toString() }))
            put("history", JsonArray(snapshot.history.map { row ->
                buildJsonObject {
                    put("profileId", row.profileId)
                    put("viewerId", row.viewerId)
                    put("type", row.type.name)
                    put("itemId", row.itemId)
                    put("name", row.name)
                    put("watchedAt", row.watchedAt)
                    row.finished?.let { put("finished", it) }
                    put("positionMs", row.positionMs)
                    put("durationMs", row.durationMs)
                    put("canonicalId", row.canonicalId)
                    put("releaseYear", row.releaseYear)
                }
            }.sortedBy { it.toString() }))
            put("progress", JsonArray(snapshot.continueWatching.map { row ->
                buildJsonObject {
                    put("profileId", row.profileId)
                    put("viewerId", row.viewerId)
                    put("key", row.key)
                    put("title", row.title)
                    put("positionMs", row.positionMs)
                    put("durationMs", row.durationMs)
                    put("updatedAt", row.updatedAt)
                    put("canonicalId", row.canonicalId)
                    put("releaseYear", row.releaseYear)
                }
            }.sortedBy { it.toString() }))
            put("globalSettings", safeGlobalSettings(snapshot.globalSettings))
            put("viewerSettings", JsonArray(snapshot.viewers.map { viewer ->
                buildJsonObject {
                    put("serverProfileId", viewer.serverProfileId)
                    put("name", viewer.name)
                    put("maturity", viewer.maturity.name)
                    put("values", safeViewerSettings(viewer.settings))
                }
            }.sortedBy { it.toString() }))
        }
        return BridgeCrypto.sha256Hex(canonical.toString())
    }

    // ------------------------------------------------------------ apply

    private fun resolveProfile(
        snapshot: Snapshot,
        data: JsonObject,
    ): Profile? {
        if (snapshot.profiles.isEmpty()) return null
        val scope = data.str("profileScope")
        val syncId = data.str("profileSyncId")
        return snapshot.profiles.firstOrNull {
            syncId.isNotBlank() && it.syncId == syncId
        } ?: snapshot.profiles.firstOrNull { profileScope(it) == scope }
            ?: snapshot.profiles.firstOrNull {
                data.str("profileLegacyScope").isNotBlank() &&
                    profileLegacyScope(it) == data.str("profileLegacyScope")
            }
            ?: snapshot.profiles.firstOrNull {
                normalizedName(it.name) ==
                    normalizedName(data.str("profileName")) &&
                    (data.str("profileType").isBlank() ||
                        it.type.name == data.str("profileType"))
            }
            ?: snapshot.profiles.firstOrNull { it.id == snapshot.activeProfileId }
            ?: snapshot.profiles.first()
    }

    private fun resolveViewer(
        snapshot: Snapshot,
        profile: Profile,
        data: JsonObject,
    ): ViewerProfile? {
        val siblings = ViewerProfiles.forServer(snapshot.viewers, profile.id)
        val pScope = profileScope(profile)
        val syncId = data.str("viewerSyncId")
        return siblings.firstOrNull {
            syncId.isNotBlank() && it.syncId == syncId
        } ?: siblings.firstOrNull {
            viewerScope(pScope, it) == data.str("viewerScope")
        } ?: siblings.firstOrNull {
            viewerLegacyScope(profileLegacyScope(profile), it) ==
                data.str("viewerScope")
        } ?: siblings.firstOrNull {
            normalizedName(it.name) ==
                normalizedName(data.str("viewerName")) &&
                (data.str("viewerMaturity").isBlank() ||
                    it.maturity.name == data.str("viewerMaturity"))
        } ?: siblings.firstOrNull { it.isDefault }
            ?: siblings.firstOrNull()
    }

    private fun contentType(value: String): ContentType =
        ContentType.entries.firstOrNull { it.name == value } ?: ContentType.VOD

    fun applyMerged(
        snapshot: Snapshot,
        mergedInput: BridgeState,
        nowMs: Long,
    ): Applied {
        val merged = normalize(mergedInput, nowMs, snapshot.deviceId)
        val represented = mutableMapOf<String, MutableList<String>>()
        fun mark(collection: String, id: String) {
            represented.getOrPut(collection) { mutableListOf() }.add(id)
        }

        val currentFavoritesByIdentity = snapshot.favorites.associateBy {
            "${it.type.name}|${it.itemId}|${normalizedName(it.name)}"
        }
        val favorites = if (snapshot.profiles.isEmpty()) {
            snapshot.favorites
        } else {
            merged.favorites.values.filter { !it.deleted }
                .sortedByDescending { BridgeCrypto.timestampMs(it.updatedAt) }
                .mapNotNull { record ->
                    val data = record.data
                    val profile = resolveProfile(snapshot, data)
                        ?: return@mapNotNull null
                    val viewer = resolveViewer(snapshot, profile, data)
                    val type = contentType(data.str("type"))
                    val current = currentFavoritesByIdentity[
                        "${type.name}|${data.str("itemId")}|" +
                            normalizedName(data.str("name"))
                    ]
                    mark("favorites", record.id)
                    FavItem(
                        profileId = profile.id,
                        type = type,
                        itemId = data.str("itemId"),
                        name = data.str("name"),
                        icon = sanitizeArtUrl(data.str("icon"))
                            .ifBlank { current?.icon.orEmpty() },
                        ext = data.str("ext"),
                        // Local-only: a synced record never carries it.
                        directUrl = current?.directUrl.orEmpty(),
                        addedAt = data.long("addedAt").takeIf { it > 0 }
                            ?: BridgeCrypto.timestampMs(record.updatedAt),
                        categoryId = data.str("categoryId"),
                        isAdult = data.bool("isAdult"),
                        viewerId = viewer?.id.orEmpty(),
                        canonicalId = data.str("canonicalId")
                            .ifBlank { current?.canonicalId.orEmpty() },
                        releaseYear = data.long("releaseYear").toInt()
                            .takeIf { it > 0 } ?: current?.releaseYear ?: 0,
                    )
                }.distinctBy {
                    "${it.profileId}|${it.viewerId}|${it.type.name}|${it.itemId}"
                }
        }

        val currentHistoryByIdentity = snapshot.history.associateBy {
            "${it.type.name}|${it.itemId}|${normalizedName(it.name)}"
        }
        val history = if (snapshot.profiles.isEmpty()) {
            snapshot.history
        } else {
            val rows = merged.history.values.filter { !it.deleted }
                .sortedByDescending { BridgeCrypto.timestampMs(it.updatedAt) }
                .mapNotNull { record ->
                    val data = record.data
                    val profile = resolveProfile(snapshot, data)
                        ?: return@mapNotNull null
                    val viewer = resolveViewer(snapshot, profile, data)
                    val type = contentType(data.str("type"))
                    val current = currentHistoryByIdentity[
                        "${type.name}|${data.str("itemId")}|" +
                            normalizedName(data.str("name"))
                    ]
                    mark("history", record.id)
                    HistoryItem(
                        profileId = profile.id,
                        type = type,
                        itemId = data.str("itemId"),
                        name = data.str("name"),
                        icon = sanitizeArtUrl(data.str("icon"))
                            .ifBlank { current?.icon.orEmpty() },
                        ext = data.str("ext"),
                        directUrl = current?.directUrl.orEmpty(),
                        watchedAt = data.long("watchedAt").takeIf { it > 0 }
                            ?: BridgeCrypto.timestampMs(record.updatedAt),
                        finished = data["finished"]?.jsonPrimitive?.booleanOrNull,
                        positionMs = data.long("positionMs"),
                        durationMs = data.long("durationMs"),
                        categoryId = data.str("categoryId"),
                        isAdult = data.bool("isAdult"),
                        viewerId = viewer?.id.orEmpty(),
                        canonicalId = data.str("canonicalId")
                            .ifBlank { current?.canonicalId.orEmpty() },
                        releaseYear = data.long("releaseYear").toInt()
                            .takeIf { it > 0 } ?: current?.releaseYear ?: 0,
                    )
                }
            // Same per-(profile, viewer) cap the app enforces.
            val counts = mutableMapOf<Pair<String, String>, Int>()
            rows.filter { row ->
                val key = row.profileId to row.viewerId
                val count = (counts[key] ?: 0) + 1
                counts[key] = count
                count <= 100
            }
        }

        val currentContinueByIdentity = snapshot.continueWatching.associateBy {
            "${it.type.name}|${it.itemId}|${it.episodeId}|${normalizedName(it.title)}"
        }
        val continueWatching = if (snapshot.profiles.isEmpty()) {
            snapshot.continueWatching
        } else {
            val rows = merged.progress.values.filter { !it.deleted }
                .sortedByDescending { BridgeCrypto.timestampMs(it.updatedAt) }
                .mapNotNull { record ->
                    val data = record.data
                    val profile = resolveProfile(snapshot, data)
                        ?: return@mapNotNull null
                    val viewer = resolveViewer(snapshot, profile, data)
                    val type = contentType(data.str("type"))
                    val current = currentContinueByIdentity[
                        "${type.name}|${data.str("itemId")}|" +
                            "${data.str("episodeId")}|" +
                            normalizedName(data.str("title"))
                    ]
                    mark("progress", record.id)
                    ContinueItem(
                        profileId = profile.id,
                        key = data.str("key").ifBlank {
                            "${type.name}_${data.str("itemId")}_" +
                                data.str("episodeId")
                        },
                        title = data.str("title"),
                        icon = sanitizeArtUrl(data.str("icon"))
                            .ifBlank { current?.icon.orEmpty() },
                        type = type,
                        itemId = data.str("itemId"),
                        episodeId = data.str("episodeId"),
                        ext = data.str("ext"),
                        directUrl = current?.directUrl.orEmpty(),
                        positionMs = data.long("positionMs"),
                        durationMs = data.long("durationMs"),
                        updatedAt = data.long("updatedAtMs").takeIf { it > 0 }
                            ?: BridgeCrypto.timestampMs(record.updatedAt),
                        categoryId = data.str("categoryId"),
                        isAdult = data.bool("isAdult"),
                        viewerId = viewer?.id.orEmpty(),
                        canonicalId = data.str("canonicalId")
                            .ifBlank { current?.canonicalId.orEmpty() },
                        releaseYear = data.long("releaseYear").toInt()
                            .takeIf { it > 0 } ?: current?.releaseYear ?: 0,
                    )
                }
            val counts = mutableMapOf<Pair<String, String>, Int>()
            CatalogQuery.dedupeContinueLatest(rows).filter { row ->
                val key = row.profileId to row.viewerId
                val count = (counts[key] ?: 0) + 1
                counts[key] = count
                count <= 50
            }
        }

        // Downloads stay entirely local and untouched by Bridge.
        val downloads = snapshot.downloads

        var globalSettings = snapshot.globalSettings
        merged.settings["global"]?.takeIf { !it.deleted }?.let { record ->
            val values = record.data["values"] as? JsonObject
            if (values != null) {
                globalSettings = applyGlobalSettings(globalSettings, values)
                mark("settings", "global")
            }
        }

        // Per-group settings win over the legacy whole record,
        // oldest group first so the newest edit per group lands last.
        merged.settings.values
            .filter { !it.deleted && it.data.str("kind") == "global-group" }
            .sortedBy { BridgeCrypto.timestampMs(it.updatedAt) }
            .forEach { record ->
                val values = record.data["values"] as? JsonObject
                    ?: return@forEach
                globalSettings = applyGlobalSettings(globalSettings, values)
                mark("settings", record.id)
            }

        var viewers = snapshot.viewers
        merged.settings.values
            .filter { !it.deleted && it.data.str("kind") == "viewer" }
            .forEach { record ->
                val profile = resolveProfile(snapshot, record.data)
                    ?: return@forEach
                val viewer = resolveViewer(snapshot, profile, record.data)
                    ?: return@forEach
                val values = record.data["values"] as? JsonObject
                    ?: return@forEach
                viewers = viewers.map {
                    if (it.id == viewer.id) {
                        it.copy(
                            settings = applyViewerSettings(
                                it.settings, values, profile.id,
                            ),
                        )
                    } else {
                        it
                    }
                }
                mark("settings", record.id)
            }

        val deviceNames = merged.settings.values
            .filter { !it.deleted && it.data.str("kind") == "device" }
            .sortedByDescending { BridgeCrypto.timestampMs(it.updatedAt) }
            .map { it.data.str("name").ifBlank { "Device" } }
            .distinct()
        merged.settings["device:${snapshot.deviceId}"]
            ?.takeIf { !it.deleted }
            ?.let { mark("settings", it.id) }

        // Adopt convergent sync UUIDs from records matched to local
        // profiles/viewers (by UUID, legacy scope or name).
        var adoptedProfiles = snapshot.profiles
        var adoptedViewers = viewers
        merged.settings.values
            .filter { !it.deleted }
            .forEach { record ->
                val remoteProfile = record.data.str("profileSyncId")
                val remoteViewer = record.data.str("viewerSyncId")
                if (remoteProfile.isBlank() && remoteViewer.isBlank()) {
                    return@forEach
                }
                val profile = resolveProfile(snapshot, record.data)
                    ?: return@forEach
                if (remoteProfile.isNotBlank()) {
                    adoptedProfiles = adoptedProfiles.map {
                        if (it.id == profile.id) {
                            it.copy(
                                syncId = adoptSyncId(it.syncId, remoteProfile),
                            )
                        } else {
                            it
                        }
                    }
                }
                if (remoteViewer.isNotBlank()) {
                    val viewer = resolveViewer(snapshot, profile, record.data)
                    if (viewer != null) {
                        adoptedViewers = adoptedViewers.map {
                            if (it.id == viewer.id) {
                                it.copy(
                                    syncId = adoptSyncId(
                                        it.syncId, remoteViewer,
                                    ),
                                )
                            } else {
                                it
                            }
                        }
                    }
                }
            }

        return Applied(
            profiles = adoptedProfiles,
            favorites = favorites,
            history = history,
            continueWatching = continueWatching,
            downloads = downloads,
            globalSettings = globalSettings,
            viewers = adoptedViewers,
            representedIds = represented.mapValues { it.value.distinct() },
            deviceNames = deviceNames,
        )
    }

    // ------------------------------------------------------------ debug

    data class DebugInput(
        val appVersion: String,
        val androidSdk: Int,
        val deviceModel: String,
        val catalogCounts: Triple<Int, Int, Int>,
        val catalogFetchedAtMs: Long,
        val catalogLoading: Boolean,
        val catalogUpdating: Boolean,
        val pendingAutoRefresh: Boolean,
        val catalogRefreshPrompt: Boolean,
        val autoRefresh: String,
        val catalogDiff: Discovery.CatalogDiff,
        val newEpisodeIds: Map<String, Set<String>>,
        val snapshot: Snapshot,
        val bridge: BridgeLocalState,
        val nowMs: Long,
    )

    private val debugForbidden = Regex(
        "(password|passwd|username|credential|token|secret|stream|m3u|xtream|server|url|uri|api_?key|cookie|auth|pairing|vault|direct|storage)",
        RegexOption.IGNORE_CASE,
    )
    private val anyUrl = Regex("^(https?|rtmp|rtsp)://", RegexOption.IGNORE_CASE)

    /** Recursive last line of defence for the debug export. */
    fun sanitizeDebug(value: JsonElement): JsonElement = when (value) {
        is JsonObject -> JsonObject(
            value.filterKeys { !debugForbidden.containsMatchIn(it) }
                .mapValues { sanitizeDebug(it.value) },
        )
        is JsonArray -> JsonArray(value.map { sanitizeDebug(it) })
        is JsonPrimitive -> {
            if (value.isString && anyUrl.containsMatchIn(value.content)) {
                JsonPrimitive("[redacted-url]")
            } else {
                value
            }
        }
        JsonNull -> JsonNull
    }

    /**
     * Safe debug report: catalog counts, NEW/NEW EP reasons, resume,
     * refresh and badge state, Bridge record counts.
     * No credentials, no URLs, no pairing code, no profile ids.
     */
    fun debugExport(input: DebugInput): String {
        val snapshot = input.snapshot
        val diff = input.catalogDiff
        val badgeRows = diff.items.take(200).map { item ->
            val key = Taste.itemKey(item)
            val exact = input.newEpisodeIds.entries
                .firstOrNull { it.key.endsWith("_${item.type.name}_${item.id}") }
                ?.value.orEmpty()
            buildJsonObject {
                put("title", item.name)
                put("type", item.type.name)
                put("itemId", item.id)
                put(
                    "badge",
                    when {
                        key in diff.suppressedBadgeKeys -> "suppressed"
                        exact.isNotEmpty() ||
                            key in diff.newEpisodeSeriesKeys -> "NEW EP"
                        key in diff.newTitleKeys -> "NEW"
                        else -> "recent"
                    },
                )
                put(
                    "reason",
                    when {
                        key in diff.suppressedBadgeKeys ->
                            "cleared by browse/refresh or detail entry"
                        exact.isNotEmpty() ->
                            "exact new episode ids from detail refresh"
                        key in diff.newEpisodeSeriesKeys ->
                            "series server stamp moved forward"
                        key in diff.newTitleKeys ->
                            "first-seen title in catalog diff"
                        else -> "recent server added stamp"
                    },
                )
                put("serverAddedSecs", item.added)
                put("exactNewEpisodeCount", exact.size)
            }
        }
        val report = buildJsonObject {
            put("kind", "streamora-bridge-debug")
            put("generatedAt", BridgeCrypto.timestamp(input.nowMs))
            put("appVersion", input.appVersion)
            put("androidSdk", input.androidSdk)
            put("deviceModel", input.deviceModel)
            put("catalog", buildJsonObject {
                put("liveCount", input.catalogCounts.first)
                put("movieCount", input.catalogCounts.second)
                put("seriesCount", input.catalogCounts.third)
                put("fetchedAtMs", input.catalogFetchedAtMs)
                put("loading", input.catalogLoading)
                put("updating", input.catalogUpdating)
            })
            put("refresh", buildJsonObject {
                put("autoRefresh", input.autoRefresh)
                put("pendingAutoRefresh", input.pendingAutoRefresh)
                put("promptShowing", input.catalogRefreshPrompt)
                put("catalogFetchedAtMs", input.catalogFetchedAtMs)
            })
            put("badges", buildJsonObject {
                put("newTitleCount", diff.newTitleCount)
                put("updatedSeriesCount", diff.updatedSeriesCount)
                put("newTitleKeys", diff.newTitleKeys.size)
                put("newEpisodeSeriesKeys", diff.newEpisodeSeriesKeys.size)
                put("suppressedBadgeKeys", diff.suppressedBadgeKeys.size)
                put(
                    "exactNewEpisodeSeries",
                    input.newEpisodeIds.count { it.value.isNotEmpty() },
                )
                put(
                    "exactNewEpisodeTotal",
                    input.newEpisodeIds.values.sumOf { it.size },
                )
                put("rows", JsonArray(badgeRows))
            })
            put("favorites", buildJsonObject {
                put("count", snapshot.favorites.size)
                put("rows", JsonArray(snapshot.favorites.take(200).map { row ->
                    buildJsonObject {
                        put("title", row.name)
                        put("type", row.type.name)
                        put("itemId", row.itemId)
                        put("addedAtMs", row.addedAt)
                    }
                }))
            })
            put("resume", buildJsonObject {
                put("continueCount", snapshot.continueWatching.size)
                put("historyCount", snapshot.history.size)
                put("continue", JsonArray(
                    snapshot.continueWatching.take(200).map { row ->
                        buildJsonObject {
                            put("title", row.title)
                            put("type", row.type.name)
                            put("itemId", row.itemId)
                            put("episodeId", row.episodeId)
                            put("positionMs", row.positionMs)
                            put("durationMs", row.durationMs)
                            put("updatedAtMs", row.updatedAt)
                        }
                    },
                ))
                put("history", JsonArray(snapshot.history.take(200).map { row ->
                    buildJsonObject {
                        put("title", row.name)
                        put("type", row.type.name)
                        put("itemId", row.itemId)
                        put("watchedAtMs", row.watchedAt)
                        row.finished?.let { put("finished", it) }
                        put("positionMs", row.positionMs)
                        put("durationMs", row.durationMs)
                    }
                }))
            })
            put("diagnostics", Diagnostics.snapshotText())
            put("settingsSummary", buildJsonObject {
                val s = snapshot.globalSettings
                put("designTheme", s.designTheme)
                put("themePack", s.themePack)
                put("accent", s.accent)
                put("streamFormat", s.streamFormat.name)
                put("bufferProfile", s.bufferProfile.name)
                put("autoRefresh", s.autoRefresh)
                put("dataSaver", s.dataSaver)
                put("reduceMotion", s.reduceMotion)
                put("bouncyAnimations", s.bouncyAnimations)
            })
            put("bridge", buildJsonObject {
                put("enabled", input.bridge.enabled)
                put("status", input.bridge.status)
                put("lastSyncedAtMs", input.bridge.lastSyncedAtMs)
                put("lastVersion", input.bridge.lastVersion)
                put("recordCounts", buildJsonObject {
                    BridgeCrypto.COLLECTIONS.forEach { collection ->
                        put(
                            collection,
                            input.bridge.shadow.collection(collection).size,
                        )
                    }
                })
                put(
                    "deviceNames",
                    JsonArray(
                        input.bridge.shadow.settings.values
                            .filter {
                                !it.deleted && it.data.str("kind") == "device"
                            }
                            .map { JsonPrimitive(it.data.str("name")) },
                    ),
                )
            })
        }
        val pretty = Json { prettyPrint = true }
        return pretty.encodeToString(sanitizeDebug(report))
    }
}

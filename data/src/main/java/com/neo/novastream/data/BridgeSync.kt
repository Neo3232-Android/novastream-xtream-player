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
 * name+maturity. On apply, rows are remapped ONLY to a strictly
 * matching local profile (sync UUID, scope, legacy scope, or unique
 * name+type) — never to the active profile (audit v1.2.226: unknown-
 * profile rows polluted the active profile). Unknown-profile records
 * are held in the vault/shadow untouched until that profile exists
 * here. A known profile's unknown viewer is created (name/maturity/
 * settings propagate) instead of being folded into the default
 * viewer; only the legacy unnamed/"Main" adult viewer maps to the
 * default. Local-only fields such as directUrl are preserved.
 * Downloads are entirely local and never enter Bridge sync
 * (v1.2.191).
 */
object BridgeSync {

    /** Newest favorites kept per profile+viewer scope in the vault. */
    const val MAX_FAVORITES_PER_SCOPE = 1000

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
        /** App version stamped into locally written records
         *  (CrossPlatformSync xp_app). "" until the host passes
         *  it; stamping still records protocol/platform/caps. */
        val appVersion: String = "",
        // Watched / My List groups / hidden categories / taste
        // (integration K): transported as per-row records in
        // the settings collection (kinds watched/fav-group/
        // hidden-category/taste) so reference clients preserve
        // them instead of dropping an unknown collection.
        val watched: List<FavItem> = emptyList(),
        val favGroups: List<FavGroup> = emptyList(),
        val hiddenCategories: List<HiddenCategory> = emptyList(),
        val tasteSignals: List<TasteEntry> = emptyList(),
    )

    /**
     * Atomic-apply rollback decision (Phase 5), pure: when
     * persisting an [Applied] fails after in-memory state was
     * swapped, each field still equal to the applied value
     * returns to [previous]; a field the user edited during
     * the failed apply differs from applied and is kept, so
     * rollback never eats a live edit. Identity fields
     * (represented/held/deviceNames) carry over from current.
     */
    fun rollbackApplied(
        current: Applied,
        applied: Applied,
        previous: Applied,
    ): Applied = current.copy(
        favorites = if (current.favorites == applied.favorites) {
            previous.favorites
        } else {
            current.favorites
        },
        history = if (current.history == applied.history) {
            previous.history
        } else {
            current.history
        },
        continueWatching =
            if (current.continueWatching == applied.continueWatching) {
                previous.continueWatching
            } else {
                current.continueWatching
            },
        downloads = if (current.downloads == applied.downloads) {
            previous.downloads
        } else {
            current.downloads
        },
        globalSettings =
            if (current.globalSettings == applied.globalSettings) {
                previous.globalSettings
            } else {
                current.globalSettings
            },
        viewers = if (current.viewers == applied.viewers) {
            previous.viewers
        } else {
            current.viewers
        },
        profiles = if (current.profiles == applied.profiles) {
            previous.profiles
        } else {
            current.profiles
        },
        watched = if (current.watched == applied.watched) {
            previous.watched
        } else {
            current.watched
        },
        favGroups = if (current.favGroups == applied.favGroups) {
            previous.favGroups
        } else {
            current.favGroups
        },
        hiddenCategories =
            if (current.hiddenCategories == applied.hiddenCategories) {
                previous.hiddenCategories
            } else {
                current.hiddenCategories
            },
        tasteSignals =
            if (current.tasteSignals == applied.tasteSignals) {
                previous.tasteSignals
            } else {
                current.tasteSignals
            },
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
        /** Newer-protocol records held (not applied, not
         *  represented, never tombstoned) per collection. They
         *  stay in the caller's shadow/vault untouched. */
        val heldRecordIds: Map<String, List<String>> = emptyMap(),
        val watched: List<FavItem> = emptyList(),
        val favGroups: List<FavGroup> = emptyList(),
        val hiddenCategories: List<HiddenCategory> = emptyList(),
        val tasteSignals: List<TasteEntry> = emptyList(),
    )

    // Only explicitly GLOBAL-classified fields may enter/leave a
    // global settings record (SettingsRegistry, audit v1.2.226):
    // viewer, secret, device-local AND not-yet-classified fields
    // are all excluded, so a future secret-shaped field cannot
    // leak by default. The per-viewer subset syncs in viewer
    // records, so the global record must neither carry its photo
    // URLs/pinned profile ids nor overwrite it on apply.
    private fun isGlobalSetting(field: String): Boolean =
        SettingsRegistry.classify(field) ==
            SettingsRegistry.SyncClass.GLOBAL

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

    /** Scope identity fields every per-row record carries. */
    private fun scopeFields(
        snapshot: Snapshot,
        profileId: String,
        viewerId: String,
    ): JsonObject {
        val (pScope, vScope, viewer) =
            rowScopes(snapshot, profileId, viewerId)
        val profile = snapshot.profiles
            .firstOrNull { it.id == profileId }
        return buildJsonObject {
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
        }
    }

    // ------------------------------------------------------------ helpers

    // Phase 5: accessors are TOTAL. A poisoned record whose
    // field is an object/array instead of a primitive used to
    // throw from jsonPrimitive and abort the whole apply —
    // every sync, forever, since the record stays in the
    // vault. Wrong-typed fields now read as absent, so that
    // one record is held/skipped and the rest apply.
    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonObject.long(key: String): Long =
        (this[key] as? JsonPrimitive)?.longOrNull ?: 0L

    private fun JsonObject.int(key: String): Int = long(key).toInt()

    private fun JsonObject.bool(key: String): Boolean =
        (this[key] as? JsonPrimitive)?.booleanOrNull ?: false

    private fun JsonObject.stringList(key: String): List<String> =
        (this[key] as? JsonArray)?.mapNotNull {
            (it as? JsonPrimitive)?.contentOrNull
        } ?: emptyList()

    fun sanitizeArtUrl(value: String): String {
        if (value.isBlank()) return ""
        val uri = runCatching { URI(value.trim()) }.getOrNull() ?: return ""
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return ""
        if (uri.host.isNullOrBlank() || uri.userInfo != null) return ""
        val path = uri.path.orEmpty()
        // Audit2 #29: /movie/user/pass/123.jpg carries stream
        // credentials in the path despite the image extension.
        val segments = path.split('/').filter { it.isNotBlank() }
        if (segments.size >= 4 &&
            segments[0].lowercase() in
            setOf("live", "movie", "series", "timeshift")
        ) {
            return ""
        }
        if (Regex("\\.(m3u8?|ts|mp4|mkv)$", RegexOption.IGNORE_CASE)
                .containsMatchIn(path)
        ) {
            return ""
        }
        // Batch2 cast safety: bare Xtream /USER/PASS/id.ext
        // (no type segment) slipped past the typed-shape check
        // above and could persist the login as synced artwork.
        // Delegate to the one credential detector, and also
        // drop the bare art form /USER/PASS/123.jpg (numeric
        // id, image extension) in this sync-only context.
        // Query/fragment are stripped from the output below,
        // so only path credentials force a drop here.
        if (CredentialUrls.hasCredentials(
                value.trim().substringBefore('?')
                    .substringBefore('#'),
            )
        ) {
            return ""
        }
        if (segments.size == 3) {
            val stem = segments[2]
                .substringBeforeLast('.', segments[2])
            if (stem.isNotEmpty() && stem.all { it.isDigit() }) {
                return ""
            }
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
    /** Record data without CrossPlatformSync xp_* metadata, so
     *  stamping/origin differences never look like a content
     *  edit (which would re-timestamp and clobber a peer). */
    private fun withoutXp(data: JsonObject): JsonObject =
        JsonObject(data.filterKeys {
            it != CrossPlatformSync.KEY_PROTOCOL &&
                it != CrossPlatformSync.KEY_PLATFORM &&
                it != CrossPlatformSync.KEY_APP &&
                it != CrossPlatformSync.KEY_CAPS
        })

    private fun localTimestamp(
        shadow: BridgeRecord?,
        data: JsonObject,
        eventMs: Long,
        nowMs: Long,
        preferRemoteFirst: Boolean,
    ): Long = when {
        shadow != null && !shadow.deleted &&
            withoutXp(shadow.data).let { shadowData ->
                // Unknown fields from another platform are not a
                // local edit either: compare only keys this build
                // writes (the local data's keys).
                JsonObject(shadowData.filterKeys { it in data }) ==
                    withoutXp(data) &&
                    data.keys.all { it in shadowData }
            } ->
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

    private fun watchedId(pScope: String, vScope: String, row: FavItem) =
        "watched:$pScope:$vScope:${row.type.name}:${row.itemId}"

    private fun favGroupId(
        pScope: String,
        vScope: String,
        row: FavGroup,
    ) = "favgroup:$pScope:$vScope:" +
        BridgeCrypto.sha256Hex(normalizedName(row.name)).take(16)

    private fun hiddenId(pScope: String, row: HiddenCategory) =
        "hidden:$pScope:${row.type.name}:${row.categoryId}"

    private fun tasteId(pScope: String, vScope: String, row: TasteEntry) =
        "taste:$pScope:$vScope:${row.type.name}:${row.itemId}"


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
        return JsonObject(encoded.filterKeys { isGlobalSetting(it) })
    }

    fun safeViewerSettings(settings: ViewerSettings): JsonObject {
        // Only classified viewer fields travel; a future
        // ViewerSettings field stays local until classified.
        val encoded = BridgeCrypto.json.encodeToJsonElement(
            ViewerSettings.serializer(), settings,
        ).jsonObject.filterKeys {
            it in SettingsRegistry.viewerFields
        }.toMutableMap()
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

    /**
     * Decode settings salvaging per field (Phase 5): one
     * poisoned field (wrong JSON type from a buggy/hostile
     * peer) used to fail the whole settings record. Fields
     * are admitted one at a time; a field that breaks decode
     * is dropped and the rest still apply.
     */
    private fun <T> decodeSettingsSalvaging(
        base: MutableMap<String, JsonElement>,
        incoming: JsonObject,
        admit: (String) -> Boolean,
        decode: (JsonObject) -> T,
        current: T,
    ): T {
        val merged = base.toMutableMap()
        var decoded = runCatching { decode(JsonObject(merged)) }
            .getOrDefault(current)
        for ((key, value) in incoming) {
            if (!admit(key) || key !in merged) continue
            val trial = merged.toMutableMap()
            trial[key] = value
            val result = runCatching { decode(JsonObject(trial)) }
                .getOrNull() ?: continue
            merged[key] = value
            decoded = result
        }
        return decoded
    }

    private fun applyGlobalSettings(
        current: AppSettings,
        data: JsonObject,
    ): AppSettings {
        if (data.isEmpty()) return current
        val base = BridgeCrypto.json.encodeToJsonElement(
            AppSettings.serializer(), current,
        ).jsonObject.toMutableMap()
        val decoded = decodeSettingsSalvaging(
            base, data, ::isGlobalSetting,
            { obj ->
                BridgeCrypto.json.decodeFromJsonElement(
                    AppSettings.serializer(), obj,
                )
            },
            current,
        )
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
            diagnosticsEnabled = current.diagnosticsEnabled,
            schemaVersion = current.schemaVersion,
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
            followedActorAlerts = current.followedActorAlerts,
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
        val base = BridgeCrypto.json.encodeToJsonElement(
            ViewerSettings.serializer(), current,
        ).jsonObject.toMutableMap()
        val decoded = decodeSettingsSalvaging(
            base, data,
            { it in SettingsRegistry.viewerFields },
            { obj ->
                BridgeCrypto.json.decodeFromJsonElement(
                    ViewerSettings.serializer(), obj,
                )
            },
            current,
        )
        val localPhotos = current.followedActors.associate { value ->
            val parts = value.split("|")
            parts.firstOrNull().orEmpty() to parts.getOrNull(2).orEmpty()
        }
        // Old peer record: indigo with no marker is the old
        // default, not an explicit choice — migrate it instead
        // of inheriting this device's marker. A removed
        // Midnight accent is not in ACCENTS, so it falls back
        // to Deep Ocean below; explicit others are preserved.
        val remoteAccent = (data["accent"] as? JsonPrimitive)
            ?.contentOrNull
        val migratedAccent = when {
            remoteAccent == "indigo" &&
                "accentDefaultVersion" !in data ->
                AppSettings.DEFAULT_ACCENT
            decoded.accent in AppSettings.ACCENTS -> decoded.accent
            else -> AppSettings.DEFAULT_ACCENT
        }
        return decoded.copy(
            accent = migratedAccent,
            accentDefaultVersion =
                decoded.accentDefaultVersion.coerceAtLeast(2),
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
            followedActorAlerts = decoded.followedActorAlerts
                .filter { it.count { c -> c == '|' } >= 5 }
                .distinct().take(300),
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

    // ------------------------------------------------- cross-platform

    /** Field names this build writes into Bridge records. A
     *  shadow key outside this set (and outside the local data)
     *  belongs to another platform and survives a local rewrite;
     *  a known key absent locally is a deliberate delete. */
    private val knownRecordKeys = setOf(
        "profileScope", "profileName", "profileType", "viewerScope",
        "viewerName", "viewerMaturity", "profileSyncId",
        "viewerSyncId", "profileLegacyScope", "type", "itemId",
        "name", "icon", "ext", "categoryId", "isAdult",
        "canonicalId", "releaseYear", "addedAt", "watchedAt",
        "finished", "positionMs", "durationMs", "key", "title",
        "episodeId", "positionSec", "durationSec", "completed",
        "updatedAtMs", "kind", "values", "group", "deviceId",
        "platform", "lastSeenAtMs", "groupName", "itemKeys",
        "genre", "cast", "director", "signal",
        CrossPlatformSync.KEY_PROTOCOL,
        CrossPlatformSync.KEY_PLATFORM,
        CrossPlatformSync.KEY_APP,
        CrossPlatformSync.KEY_CAPS,
    )

    private fun mergePreservingUnknownFields(
        localData: JsonObject,
        shadowData: JsonObject,
    ): JsonObject {
        val merged = CrossPlatformSync.mergePreservingUnknown(
            localData, shadowData,
            knownKeys = knownRecordKeys + localData.keys,
        ).toMutableMap()
        // Settings records nest their payload under "values":
        // preserve unknown settings keys the same way.
        val localValues = localData["values"] as? JsonObject
        val shadowValues = shadowData["values"] as? JsonObject
        if (localValues != null && shadowValues != null) {
            merged["values"] =
                CrossPlatformSync.mergePreservingUnknown(
                    localValues, shadowValues,
                    knownKeys = SettingsRegistry.classifiedFields +
                        localValues.keys,
                )
        }
        return JsonObject(merged)
    }

    /**
     * Merge two vault states with the cross-platform winner
     * rule: newer updatedAt wins, exact ties break by deviceId,
     * then tombstone beats edit — identical on every platform.
     * Far-future timestamps are clamped to now+1day first (a
     * broken clock must not win forever), matching
     * BridgeCrypto.mergeStates. Held newer-protocol records
     * merge by the same rule and stay held at apply time.
     *
     * Integration: callers merging vault states should use this
     * instead of BridgeCrypto.mergeStates (see report).
     */
    fun mergeCrossPlatform(
        a: BridgeState,
        b: BridgeState,
        nowMs: Long = System.currentTimeMillis(),
    ): BridgeState {
        fun clamped(record: BridgeRecord): BridgeRecord {
            val ts = BridgeCrypto.timestampMs(record.updatedAt)
            val cap = nowMs + 86_400_000L
            return if (ts > cap) {
                record.copy(updatedAt = BridgeCrypto.timestamp(cap))
            } else {
                record
            }
        }
        fun mergeCollection(
            left: Map<String, BridgeRecord>,
            right: Map<String, BridgeRecord>,
        ): Map<String, BridgeRecord> {
            val out = LinkedHashMap<String, BridgeRecord>()
            (left.keys + right.keys).sorted().forEach { id ->
                val ra = left[id]?.let(::clamped)
                val rb = right[id]?.let(::clamped)
                out[id] = when {
                    ra == null -> rb!!
                    rb == null -> ra
                    else -> CrossPlatformSync.winner(ra, rb)
                }
            }
            return out
        }
        return BridgeState(
            favorites = mergeCollection(a.favorites, b.favorites),
            progress = mergeCollection(a.progress, b.progress),
            history = mergeCollection(a.history, b.history),
            settings = mergeCollection(a.settings, b.settings),
        )
    }

    /** Negotiate against every peer record in a vault state. */
    fun negotiatePeer(
        state: BridgeState,
    ): CrossPlatformSync.Negotiation =
        CrossPlatformSync.negotiate(
            BridgeCrypto.COLLECTIONS.flatMap { collection ->
                state.collection(collection).values
            }.map { CrossPlatformSync.metaOf(it) },
        )

    /** Newer-protocol records in [state], per collection. */
    fun heldRecordIds(
        state: BridgeState,
    ): Map<String, List<String>> =
        BridgeCrypto.COLLECTIONS.associateWith { collection ->
            CrossPlatformSync.partition(state.collection(collection))
                .second.keys.sorted()
        }.filterValues { it.isNotEmpty() }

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

        // Watched / groups / hidden / taste (integration K):
        // per-row settings-kind records, same scope identity
        // and deletion/held rules as favorites. directUrl
        // never travels.
        snapshot.watched.forEach { row ->
            val (pScope, vScope, _) =
                rowScopes(snapshot, row.profileId, row.viewerId)
            val id = watchedId(pScope, vScope, row)
            val data = buildJsonObject {
                put("kind", "watched")
                scopeFields(snapshot, row.profileId, row.viewerId)
                    .forEach { (k, v) -> put(k, v) }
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
            settings[id] = record(
                id,
                localTimestamp(
                    shadow.settings[id], data, row.addedAt, nowMs,
                    local.preferRemoteOnFirstSync,
                ),
                snapshot.deviceId, data,
            )
            mark("settings", id)
        }
        snapshot.favGroups.forEach { row ->
            val (pScope, vScope, _) =
                rowScopes(snapshot, row.profileId, row.viewerId)
            val id = favGroupId(pScope, vScope, row)
            val data = buildJsonObject {
                put("kind", "fav-group")
                scopeFields(snapshot, row.profileId, row.viewerId)
                    .forEach { (k, v) -> put(k, v) }
                put("groupName", row.name)
                put(
                    "itemKeys",
                    JsonArray(row.itemKeys.take(5000).map {
                        JsonPrimitive(it)
                    }),
                )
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
        snapshot.hiddenCategories.forEach { row ->
            val (pScope, _, _) =
                rowScopes(snapshot, row.profileId, "")
            val id = hiddenId(pScope, row)
            val data = buildJsonObject {
                put("kind", "hidden-category")
                scopeFields(snapshot, row.profileId, "")
                    .forEach { (k, v) -> put(k, v) }
                put("type", row.type.name)
                put("categoryId", row.categoryId)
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
        snapshot.tasteSignals.forEach { row ->
            val (pScope, vScope, _) =
                rowScopes(snapshot, row.profileId, row.viewerId)
            val id = tasteId(pScope, vScope, row)
            val data = buildJsonObject {
                put("kind", "taste")
                scopeFields(snapshot, row.profileId, row.viewerId)
                    .forEach { (k, v) -> put(k, v) }
                put("type", row.type.name)
                put("itemId", row.itemId)
                put("name", row.name)
                put("icon", sanitizeArtUrl(row.icon))
                put("genre", row.genre)
                put("cast", row.cast)
                put("director", row.director)
                put("categoryId", row.categoryId)
                put("signal", row.signal.name)
                put("isAdult", row.isAdult)
                put("updatedAtMs", row.updatedAt)
            }
            settings[id] = record(
                id,
                localTimestamp(
                    shadow.settings[id], data, row.updatedAt, nowMs,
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
                    // Hold, never tombstone, a record whose
                    // profile does not exist on this device
                    // (audit v1.2.226): absence here means "this
                    // device never had that server", not "the
                    // user deleted this row". The record stays in
                    // the vault until the profile is added here.
                    // Records with no profile identity at all
                    // (global/device settings) tombstone normally.
                    val data = previous?.data
                    val hasProfileIdentity = data != null && (
                        data.str("profileScope").isNotBlank() ||
                            data.str("profileSyncId").isNotBlank() ||
                            data.str("profileName").isNotBlank()
                        )
                    if (previous != null && data != null &&
                        hasProfileIdentity &&
                        resolveProfile(snapshot, data) == null
                    ) {
                        records[id] = previous
                    } else {
                        records[id] = record(
                            id = id,
                            updatedAtMs = nowMs,
                            deviceId = snapshot.deviceId,
                            data = previous?.data
                                ?: JsonObject(emptyMap()),
                            deleted = true,
                        )
                    }
                }
        }

        // Cross-platform contract (audit P2 integration):
        //  - a newer-protocol shadow record is HELD verbatim: a
        //    local row with the same id must not downgrade,
        //    restamp or tombstone it before an app update can
        //    understand it, and it is not marked represented;
        //  - an unchanged represented record keeps the shadow
        //    verbatim (origin platform + unknown fields intact,
        //    no sync-loop diff);
        //  - a changed/new local record preserves unknown fields
        //    from the shadow, then is stamped xp_*;
        //  - a locally created tombstone is stamped too;
        //  - preserved peer records are never restamped.
        collections.forEach { (collection, records) ->
            val shadowRecords = shadow.collection(collection)
            val representedIds =
                represented[collection].orEmpty().toMutableSet()
            val lastLocal =
                local.lastLocalIds[collection].orEmpty().toSet()
            records.keys.toList().forEach { id ->
                val record = records.getValue(id)
                val previous = shadowRecords[id]
                when {
                    previous != null &&
                        CrossPlatformSync.decisionFor(previous) ==
                        CrossPlatformSync.ApplyDecision
                            .HOLD_NEWER_PROTOCOL -> {
                        records[id] = previous
                        representedIds.remove(id)
                    }
                    id in representedIds && previous != null &&
                        !previous.deleted && !record.deleted &&
                        record.updatedAt == previous.updatedAt &&
                        withoutXp(previous.data).let { shadowData ->
                            JsonObject(
                                shadowData.filterKeys {
                                    it in record.data
                                },
                            ) == withoutXp(record.data)
                        } -> records[id] = previous
                    id in representedIds ||
                        (record.deleted && id in lastLocal) -> {
                        val mergedData = if (previous == null) {
                            record.data
                        } else {
                            mergePreservingUnknownFields(
                                record.data, previous.data,
                            )
                        }
                        records[id] = CrossPlatformSync.stamp(
                            record.copy(data = mergedData),
                            appVersion = snapshot.appVersion,
                        )
                    }
                    else -> Unit // preserved peer record: verbatim
                }
            }
            represented[collection] = representedIds.toMutableList()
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
        // Favorites were uncapped against the 3 MB vault limit
        // (audit v1.2.226): newest 1000 per profile+viewer scope
        // survive, excess becomes tombstones like history/progress.
        val favorites = cap(state.favorites, MAX_FAVORITES_PER_SCOPE) {
            scopeOf(it)
        }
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
        // Audit2 #30: settings kinds were uncapped against the
        // vault limit. Cap per kind+scope; excess tombstones.
        fun capKind(
            records: Map<String, BridgeRecord>,
            kind: String,
            limit: Int,
            scoped: Boolean = true,
        ): Map<String, BridgeRecord> = cap(records, limit) { record ->
            if (record.data.str("kind") == kind) {
                if (scoped) "$kind|${scopeOf(record)}" else kind
            } else {
                "other|${record.id}"
            }
        }
        var settings = state.settings
        settings = capKind(settings, "watched", 1_000)
        settings = capKind(settings, "fav-group", 200)
        settings = capKind(settings, "hidden-category", 500)
        settings = capKind(settings, "taste", 10_000)
        settings = capKind(settings, "device", 20, scoped = false)
        settings = capKind(settings, "viewer", 200)
        return BridgeState(
            favorites = compact(favorites),
            progress = compact(progress),
            history = compact(history),
            settings = compact(settings),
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
            put("watched", JsonArray(snapshot.watched.map { row ->
                buildJsonObject {
                    put("profileId", row.profileId)
                    put("viewerId", row.viewerId)
                    put("type", row.type.name)
                    put("itemId", row.itemId)
                    put("name", row.name)
                    put("addedAt", row.addedAt)
                }
            }.sortedBy { it.toString() }))
            put("favGroups", JsonArray(snapshot.favGroups.map { row ->
                buildJsonObject {
                    put("profileId", row.profileId)
                    put("viewerId", row.viewerId)
                    put("name", row.name)
                    put(
                        "itemKeys",
                        JsonArray(row.itemKeys.map { JsonPrimitive(it) }),
                    )
                }
            }.sortedBy { it.toString() }))
            put(
                "hiddenCategories",
                JsonArray(snapshot.hiddenCategories.map { row ->
                    buildJsonObject {
                        put("profileId", row.profileId)
                        put("type", row.type.name)
                        put("categoryId", row.categoryId)
                    }
                }.sortedBy { it.toString() }),
            )
            put("taste", JsonArray(snapshot.tasteSignals.map { row ->
                buildJsonObject {
                    put("profileId", row.profileId)
                    put("viewerId", row.viewerId)
                    put("type", row.type.name)
                    put("itemId", row.itemId)
                    put("signal", row.signal.name)
                    put("updatedAt", row.updatedAt)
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

    /**
     * Strict profile match (audit v1.2.226): sync UUID, scope,
     * legacy scope, or a UNIQUE name+type. No active/first-profile
     * fallback — an unknown or ambiguous profile returns null and
     * the record is held in the vault, never applied to whichever
     * profile happens to be active.
     */
    private fun resolveProfile(
        snapshot: Snapshot,
        data: JsonObject,
    ): Profile? {
        if (snapshot.profiles.isEmpty()) return null
        val scope = data.str("profileScope")
        val syncId = data.str("profileSyncId")
        fun unique(matches: List<Profile>): Profile? =
            matches.singleOrNull()
        if (syncId.isNotBlank()) {
            unique(snapshot.profiles.filter { it.syncId == syncId })
                ?.let { return it }
        }
        if (scope.isNotBlank()) {
            unique(
                snapshot.profiles.filter { profileScope(it) == scope },
            )?.let { return it }
        }
        val legacyScope = data.str("profileLegacyScope")
        if (legacyScope.isNotBlank()) {
            unique(
                snapshot.profiles.filter {
                    profileLegacyScope(it) == legacyScope
                },
            )?.let { return it }
        }
        val name = normalizedName(data.str("profileName"))
        if (name.isNotBlank()) {
            return unique(
                snapshot.profiles.filter {
                    normalizedName(it.name) == name &&
                        (data.str("profileType").isBlank() ||
                            it.type.name == data.str("profileType"))
                },
            )
        }
        return null
    }

    /**
     * Strict viewer match within [profile]: sync UUID, scope,
     * legacy scope, or unique name+maturity. The legacy unnamed /
     * "Main" adult viewer maps to the default viewer (that is who
     * pre-viewer and independently-created-default records belong
     * to, and their sync UUIDs then converge via adoption). Any
     * other unknown viewer returns null here and is created by
     * [resolveOrCreateViewer] instead of polluting the default.
     */
    private fun resolveViewer(
        snapshot: Snapshot,
        profile: Profile,
        data: JsonObject,
    ): ViewerProfile? {
        val siblings = ViewerProfiles.forServer(snapshot.viewers, profile.id)
        if (siblings.isEmpty()) return null
        val pScope = profileScope(profile)
        val syncId = data.str("viewerSyncId")
        if (syncId.isNotBlank()) {
            siblings.filter { it.syncId == syncId }.singleOrNull()
                ?.let { return it }
        }
        val vScope = data.str("viewerScope")
        if (vScope.isNotBlank()) {
            siblings.filter {
                viewerScope(pScope, it) == vScope
            }.singleOrNull()?.let { return it }
            siblings.filter {
                viewerLegacyScope(profileLegacyScope(profile), it) ==
                    vScope
            }.singleOrNull()?.let { return it }
        }
        val name = normalizedName(data.str("viewerName"))
        val maturity = data.str("viewerMaturity")
        if (name.isNotBlank()) {
            siblings.filter {
                normalizedName(it.name) == name &&
                    (maturity.isBlank() || it.maturity.name == maturity)
            }.singleOrNull()?.let { return it }
        }
        val isLegacyDefault = (name.isBlank() || name == "main") &&
            (maturity.isBlank() ||
                maturity == ViewerMaturity.ADULT.name)
        if (isLegacyDefault) {
            return siblings.firstOrNull { it.isDefault }
                ?: siblings.firstOrNull()
        }
        return null
    }

    /**
     * Resolve, or create, the viewer a record belongs to under a
     * KNOWN profile (audit v1.2.226: new viewers did not
     * propagate). Creation is bounded by the per-server cap and
     * refused when the name+maturity match is ambiguous; in both
     * cases null is returned and the record is held, not folded
     * into another viewer. [viewers] is the working list the
     * caller is building; a created viewer is appended to it.
     */
    private fun resolveOrCreateViewer(
        snapshot: Snapshot,
        profile: Profile,
        data: JsonObject,
        viewers: MutableList<ViewerProfile>,
        nowMs: Long,
    ): ViewerProfile? {
        val working = snapshot.copy(viewers = viewers)
        resolveViewer(working, profile, data)?.let { return it }
        val siblings = ViewerProfiles.forServer(viewers, profile.id)
        if (siblings.size >= ViewerProfiles.MAX_PER_SERVER) return null
        val name = ViewerProfiles.sanitizeName(data.str("viewerName"))
        // Audit2 #30: remote viewer creation validates inputs —
        // blank name or unknown maturity holds the record
        // instead of minting an ADULT "Viewer".
        if (name.isBlank()) return null
        if (data.str("viewerSyncId").length > 128) return null
        val maturityRaw = data.str("viewerMaturity")
        val maturity = ViewerMaturity.entries.firstOrNull {
            it.name == maturityRaw
        } ?: return null
        // Ambiguous existing name+maturity: hold, do not duplicate.
        if (name.isNotBlank() && siblings.any {
                normalizedName(it.name) == normalizedName(name) &&
                    it.maturity == maturity
            }
        ) {
            return null
        }
        val created = ViewerProfile(
            id = java.util.UUID.randomUUID().toString(),
            serverProfileId = profile.id,
            name = name,
            avatar = ViewerAvatars.suggest(siblings),
            maturity = maturity,
            isDefault = siblings.isEmpty(),
            createdAt = nowMs,
            settings = ViewerSettings(),
            syncId = data.str("viewerSyncId"),
        )
        viewers.add(created)
        return created
    }

    private fun contentType(value: String): ContentType =
        ContentType.entries.firstOrNull { it.name == value } ?: ContentType.VOD

    fun applyMerged(
        snapshot: Snapshot,
        mergedInput: BridgeState,
        nowMs: Long,
    ): Applied {
        // Cross-platform partition first: newer-protocol records
        // are held — not applied, not represented, and normalize
        // must not tombstone them for exceeding a cap. They stay
        // in the caller's shadow/vault (mergedInput) untouched
        // until an app update understands them. A held tombstone
        // likewise never deletes a local row.
        val held = heldRecordIds(mergedInput)
        val applicable = BridgeState(
            favorites = CrossPlatformSync.partition(
                mergedInput.favorites,
            ).first,
            progress = CrossPlatformSync.partition(
                mergedInput.progress,
            ).first,
            history = CrossPlatformSync.partition(
                mergedInput.history,
            ).first,
            settings = CrossPlatformSync.partition(
                mergedInput.settings,
            ).first,
        )
        val merged = normalize(applicable, nowMs, snapshot.deviceId)
        val represented = mutableMapOf<String, MutableList<String>>()
        fun mark(collection: String, id: String) {
            represented.getOrPut(collection) { mutableListOf() }.add(id)
        }

        // Working viewer list: viewer records are applied FIRST so
        // a viewer created on another device exists (with its
        // settings) before its favorites/history/progress rows are
        // resolved to it. Unknown-profile viewer records are held
        // (not marked represented, kept in the shadow/vault).
        val viewers = snapshot.viewers.toMutableList()
        merged.settings.values
            .filter { !it.deleted && it.data.str("kind") == "viewer" }
            .sortedBy { BridgeCrypto.timestampMs(it.updatedAt) }
            .forEach { record ->
                val profile = resolveProfile(snapshot, record.data)
                    ?: return@forEach
                val viewer = resolveOrCreateViewer(
                    snapshot, profile, record.data, viewers, nowMs,
                ) ?: return@forEach
                val values = record.data["values"] as? JsonObject
                    ?: return@forEach
                val index = viewers.indexOfFirst { it.id == viewer.id }
                if (index >= 0) {
                    viewers[index] = viewers[index].copy(
                        settings = applyViewerSettings(
                            viewers[index].settings, values, profile.id,
                        ),
                    )
                }
                mark("settings", record.id)
            }

        // Local rows whose profile is not on this device are kept
        // exactly as they are (unless their own record is an
        // explicit tombstone): applying a merge must never delete
        // rows it cannot attribute to a known profile.
        val knownProfileIds = snapshot.profiles.mapTo(HashSet()) { it.id }
        // Held newer-protocol rows are kept exactly as they are
        // locally too: holding must neither apply the peer edit
        // nor delete the local row (held tombstone included).
        val heldIds = held.mapValues { it.value.toSet() }
        fun orphanFavorites(): List<FavItem> =
            snapshot.favorites.filter { row ->
                val (pScope, vScope, _) =
                    rowScopes(snapshot, row.profileId, row.viewerId)
                val id = favoriteId(pScope, vScope, row)
                when {
                    id in heldIds["favorites"].orEmpty() -> true
                    row.profileId in knownProfileIds -> false
                    else -> merged.favorites[id]?.deleted != true
                }
            }
        fun orphanHistory(): List<HistoryItem> =
            snapshot.history.filter { row ->
                val (pScope, vScope, _) =
                    rowScopes(snapshot, row.profileId, row.viewerId)
                val id = historyId(pScope, vScope, row)
                when {
                    id in heldIds["history"].orEmpty() -> true
                    row.profileId in knownProfileIds -> false
                    else -> merged.history[id]?.deleted != true
                }
            }
        fun orphanContinue(): List<ContinueItem> =
            snapshot.continueWatching.filter { row ->
                val (pScope, vScope, _) =
                    rowScopes(snapshot, row.profileId, row.viewerId)
                val id = progressId(pScope, vScope, row)
                when {
                    id in heldIds["progress"].orEmpty() -> true
                    row.profileId in knownProfileIds -> false
                    else -> merged.progress[id]?.deleted != true
                }
            }

        val currentFavoritesByIdentity = snapshot.favorites.associateBy {
            "${it.profileId}|${it.viewerId}|${it.type.name}|" +
                "${it.itemId}|${normalizedName(it.name)}"
        }
        val favorites = if (snapshot.profiles.isEmpty()) {
            snapshot.favorites
        } else {
            val rows = merged.favorites.values.filter { !it.deleted }
                .sortedByDescending { BridgeCrypto.timestampMs(it.updatedAt) }
                .mapNotNull { record ->
                    val data = record.data
                    val profile = resolveProfile(snapshot, data)
                        ?: return@mapNotNull null
                    val viewer = resolveOrCreateViewer(
                        snapshot, profile, data, viewers, nowMs,
                    ) ?: return@mapNotNull null
                    val type = contentType(data.str("type"))
                    val current = currentFavoritesByIdentity[
                        "${profile.id}|${viewer.id}|${type.name}|" +
                            "${data.str("itemId")}|" +
                            normalizedName(data.str("name"))
                    ]
                    mark("favorites", record.id)
                    FavItem(
                        profileId = profile.id,
                        type = type,
                        itemId = data.str("itemId").take(128),
                        name = data.str("name").take(300),
                        icon = sanitizeArtUrl(data.str("icon"))
                            .ifBlank { current?.icon.orEmpty() },
                        ext = data.str("ext").take(16),
                        // Local-only: a synced record never carries it.
                        directUrl = current?.directUrl.orEmpty(),
                        addedAt = data.long("addedAt").takeIf { it > 0 }
                            ?: BridgeCrypto.timestampMs(record.updatedAt),
                        categoryId = data.str("categoryId").take(128),
                        isAdult = data.bool("isAdult"),
                        viewerId = viewer.id,
                        canonicalId = data.str("canonicalId")
                            .ifBlank { current?.canonicalId.orEmpty() },
                        releaseYear = data.long("releaseYear").toInt()
                            .takeIf { it > 0 } ?: current?.releaseYear ?: 0,
                    )
                }.distinctBy {
                    "${it.profileId}|${it.viewerId}|${it.type.name}|${it.itemId}"
                }
            // Same per-(profile, viewer) cap normalize() enforces
            // in the vault, so an applied list cannot bounce back.
            val counts = mutableMapOf<Pair<String, String>, Int>()
            rows.filter { row ->
                val key = row.profileId to row.viewerId
                val count = (counts[key] ?: 0) + 1
                counts[key] = count
                count <= MAX_FAVORITES_PER_SCOPE
            } + orphanFavorites()
        }

        val currentHistoryByIdentity = snapshot.history.associateBy {
            "${it.profileId}|${it.viewerId}|${it.type.name}|" +
                "${it.itemId}|${normalizedName(it.name)}"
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
                    val viewer = resolveOrCreateViewer(
                        snapshot, profile, data, viewers, nowMs,
                    ) ?: return@mapNotNull null
                    val type = contentType(data.str("type"))
                    val current = currentHistoryByIdentity[
                        "${profile.id}|${viewer.id}|${type.name}|" +
                            "${data.str("itemId")}|" +
                            normalizedName(data.str("name"))
                    ]
                    mark("history", record.id)
                    HistoryItem(
                        profileId = profile.id,
                        type = type,
                        itemId = data.str("itemId").take(128),
                        name = data.str("name").take(300),
                        icon = sanitizeArtUrl(data.str("icon"))
                            .ifBlank { current?.icon.orEmpty() },
                        ext = data.str("ext").take(16),
                        directUrl = current?.directUrl.orEmpty(),
                        watchedAt = data.long("watchedAt").takeIf { it > 0 }
                            ?: BridgeCrypto.timestampMs(record.updatedAt),
                        finished = (data["finished"] as? JsonPrimitive)
                            ?.booleanOrNull,
                        positionMs = data.long("positionMs"),
                        durationMs = data.long("durationMs"),
                        categoryId = data.str("categoryId").take(128),
                        isAdult = data.bool("isAdult"),
                        viewerId = viewer.id,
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
            } + orphanHistory()
        }

        val currentContinueByIdentity = snapshot.continueWatching.associateBy {
            "${it.profileId}|${it.viewerId}|${it.type.name}|" +
                "${it.itemId}|${it.episodeId}|${normalizedName(it.title)}"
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
                    val viewer = resolveOrCreateViewer(
                        snapshot, profile, data, viewers, nowMs,
                    ) ?: return@mapNotNull null
                    val type = contentType(data.str("type"))
                    val current = currentContinueByIdentity[
                        "${profile.id}|${viewer.id}|${type.name}|" +
                            "${data.str("itemId")}|" +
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
                        title = data.str("title").take(300),
                        icon = sanitizeArtUrl(data.str("icon"))
                            .ifBlank { current?.icon.orEmpty() },
                        type = type,
                        itemId = data.str("itemId").take(128),
                        episodeId = data.str("episodeId").take(128),
                        ext = data.str("ext").take(16),
                        directUrl = current?.directUrl.orEmpty(),
                        positionMs = data.long("positionMs"),
                        durationMs = data.long("durationMs"),
                        updatedAt = data.long("updatedAtMs").takeIf { it > 0 }
                            ?: BridgeCrypto.timestampMs(record.updatedAt),
                        categoryId = data.str("categoryId").take(128),
                        isAdult = data.bool("isAdult"),
                        viewerId = viewer.id,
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
            } + orphanContinue()
        }

        // Watched / groups / hidden / taste (integration K).
        // No records of a kind at all (old vault / old peer)
        // keeps local rows untouched; tombstones count as
        // records, so a real deletion still applies. Rows for
        // unknown profiles and held newer-protocol rows are
        // kept exactly as favorites orphans are.
        fun kindRecords(kind: String): List<BridgeRecord> =
            merged.settings.values.filter {
                it.data.str("kind") == kind
            }
        val heldSettings = heldIds["settings"].orEmpty()
        fun <T> orphanRows(
            rows: List<T>,
            idOf: (T) -> String,
            profileIdOf: (T) -> String,
        ): List<T> = rows.filter { row ->
            val id = idOf(row)
            when {
                id in heldSettings -> true
                profileIdOf(row) in knownProfileIds -> false
                else -> merged.settings[id]?.deleted != true
            }
        }
        val watchedRecords = kindRecords("watched")
        val watched = if (
            snapshot.profiles.isEmpty() || watchedRecords.isEmpty()
        ) {
            snapshot.watched
        } else {
            val currentByIdentity = snapshot.watched.associateBy {
                "${it.profileId}|${it.viewerId}|${it.type.name}|" +
                    "${it.itemId}|${normalizedName(it.name)}"
            }
            watchedRecords.filter { !it.deleted }
                .sortedByDescending {
                    BridgeCrypto.timestampMs(it.updatedAt)
                }
                .mapNotNull { record ->
                    val data = record.data
                    val profile = resolveProfile(snapshot, data)
                        ?: return@mapNotNull null
                    val viewer = resolveOrCreateViewer(
                        snapshot, profile, data, viewers, nowMs,
                    ) ?: return@mapNotNull null
                    val type = contentType(data.str("type"))
                    val current = currentByIdentity[
                        "${profile.id}|${viewer.id}|${type.name}|" +
                            "${data.str("itemId")}|" +
                            normalizedName(data.str("name"))
                    ]
                    mark("settings", record.id)
                    FavItem(
                        profileId = profile.id,
                        type = type,
                        itemId = data.str("itemId").take(128),
                        name = data.str("name").take(300),
                        icon = sanitizeArtUrl(data.str("icon"))
                            .ifBlank { current?.icon.orEmpty() },
                        ext = data.str("ext").take(16),
                        directUrl = current?.directUrl.orEmpty(),
                        addedAt = data.long("addedAt")
                            .takeIf { it > 0 }
                            ?: BridgeCrypto.timestampMs(
                                record.updatedAt,
                            ),
                        categoryId = data.str("categoryId").take(128),
                        isAdult = data.bool("isAdult"),
                        viewerId = viewer.id,
                        canonicalId = data.str("canonicalId")
                            .ifBlank { current?.canonicalId.orEmpty() },
                        releaseYear = data.long("releaseYear")
                            .toInt().takeIf { it > 0 }
                            ?: current?.releaseYear ?: 0,
                    )
                }.distinctBy {
                    "${it.profileId}|${it.viewerId}|" +
                        "${it.type.name}|${it.itemId}"
                } + orphanRows(
                    snapshot.watched,
                    { row ->
                        val (pScope, vScope, _) = rowScopes(
                            snapshot, row.profileId, row.viewerId,
                        )
                        watchedId(pScope, vScope, row)
                    },
                    { it.profileId },
                )
        }
        val groupRecords = kindRecords("fav-group")
        val favGroups = if (
            snapshot.profiles.isEmpty() || groupRecords.isEmpty()
        ) {
            snapshot.favGroups
        } else {
            groupRecords.filter { !it.deleted }
                .sortedByDescending {
                    BridgeCrypto.timestampMs(it.updatedAt)
                }
                .mapNotNull { record ->
                    val data = record.data
                    val profile = resolveProfile(snapshot, data)
                        ?: return@mapNotNull null
                    val viewer = resolveOrCreateViewer(
                        snapshot, profile, data, viewers, nowMs,
                    ) ?: return@mapNotNull null
                    val name = data.str("groupName")
                    if (name.isBlank()) return@mapNotNull null
                    mark("settings", record.id)
                    // Keep the local group id when this device
                    // already has the group, so UI state keyed
                    // by id survives; otherwise a stable
                    // sync-derived id both devices agree on.
                    val localId = snapshot.favGroups.firstOrNull {
                        it.profileId == profile.id &&
                            it.viewerId == viewer.id &&
                            normalizedName(it.name) ==
                            normalizedName(name)
                    }?.id
                    FavGroup(
                        id = localId ?: "sync-" +
                            BridgeCrypto.sha256Hex(record.id)
                                .take(16),
                        profileId = profile.id,
                        name = name,
                        itemKeys = data.stringList("itemKeys")
                            .take(5000),
                        viewerId = viewer.id,
                    )
                }.distinctBy {
                    "${it.profileId}|${it.viewerId}|" +
                        normalizedName(it.name)
                } + orphanRows(
                    snapshot.favGroups,
                    { row ->
                        val (pScope, vScope, _) = rowScopes(
                            snapshot, row.profileId, row.viewerId,
                        )
                        favGroupId(pScope, vScope, row)
                    },
                    { it.profileId },
                )
        }
        val hiddenRecords = kindRecords("hidden-category")
        val hiddenCategories = if (
            snapshot.profiles.isEmpty() || hiddenRecords.isEmpty()
        ) {
            snapshot.hiddenCategories
        } else {
            hiddenRecords.filter { !it.deleted }
                .mapNotNull { record ->
                    val data = record.data
                    val profile = resolveProfile(snapshot, data)
                        ?: return@mapNotNull null
                    if (data.str("categoryId").isBlank()) {
                        return@mapNotNull null
                    }
                    mark("settings", record.id)
                    HiddenCategory(
                        profileId = profile.id,
                        type = contentType(data.str("type")),
                        categoryId = data.str("categoryId").take(128),
                    )
                }.distinct() + orphanRows(
                    snapshot.hiddenCategories,
                    { row ->
                        val (pScope, _, _) = rowScopes(
                            snapshot, row.profileId, "",
                        )
                        hiddenId(pScope, row)
                    },
                    { it.profileId },
                )
        }
        val tasteRecords = kindRecords("taste")
        val tasteSignals = if (
            snapshot.profiles.isEmpty() || tasteRecords.isEmpty()
        ) {
            snapshot.tasteSignals
        } else {
            tasteRecords.filter { !it.deleted }
                .sortedByDescending {
                    BridgeCrypto.timestampMs(it.updatedAt)
                }
                .mapNotNull { record ->
                    val data = record.data
                    val profile = resolveProfile(snapshot, data)
                        ?: return@mapNotNull null
                    val viewer = resolveOrCreateViewer(
                        snapshot, profile, data, viewers, nowMs,
                    ) ?: return@mapNotNull null
                    mark("settings", record.id)
                    TasteEntry(
                        profileId = profile.id,
                        type = contentType(data.str("type")),
                        itemId = data.str("itemId").take(128),
                        name = data.str("name").take(300),
                        icon = sanitizeArtUrl(data.str("icon")),
                        genre = data.str("genre"),
                        cast = data.str("cast"),
                        director = data.str("director"),
                        categoryId = data.str("categoryId").take(128),
                        signal = runCatching {
                            TasteSignal.valueOf(data.str("signal"))
                        }.getOrDefault(TasteSignal.LIKE),
                        updatedAt = data.long("updatedAtMs")
                            .takeIf { it > 0 }
                            ?: BridgeCrypto.timestampMs(
                                record.updatedAt,
                            ),
                        isAdult = data.bool("isAdult"),
                        viewerId = viewer.id,
                    )
                }.distinctBy {
                    "${it.profileId}|${it.viewerId}|" +
                        "${it.type.name}|${it.itemId}"
                } + orphanRows(
                    snapshot.tasteSignals,
                    { row ->
                        val (pScope, vScope, _) = rowScopes(
                            snapshot, row.profileId, row.viewerId,
                        )
                        tasteId(pScope, vScope, row)
                    },
                    { it.profileId },
                )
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

        // Viewer records were applied first (see above).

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
        var adoptedViewers: List<ViewerProfile> = viewers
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
                    val viewer = resolveViewer(
                        snapshot.copy(viewers = adoptedViewers),
                        profile, record.data,
                    )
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
            heldRecordIds = held,
            watched = watched,
            favGroups = favGroups,
            hiddenCategories = hiddenCategories,
            tasteSignals = tasteSignals,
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

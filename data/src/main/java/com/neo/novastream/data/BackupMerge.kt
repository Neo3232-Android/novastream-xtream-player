package com.neo.novastream.data

import java.util.UUID

/**
 * Pure backup-import merge (audit v1.2.83).
 *
 * Imported profile IDs are never trusted as-is: a non-UUID id (path
 * traversal / collision bait) is replaced with a fresh UUID. The old
 * import replaced the id but left favorites/history pointing at the
 * ORIGINAL id, so every saved row for a remapped profile silently
 * became an orphan that no profile could ever show. This merge
 * returns the old-id -> final-id map so saved rows are remapped to
 * the profile they actually belong to, and rows whose profile is
 * neither in the backup nor already on this device are dropped
 * instead of being stored as unreachable orphans.
 */
object BackupMerge {

    data class ProfileMerge(
        val profiles: List<Profile>,
        /** Imported profile id -> id it has on this device. */
        val idMap: Map<String, String>,
        /** Profiles actually added (already-present ones excluded). */
        val added: Int,
    )

    fun mergeProfiles(
        existing: List<Profile>,
        imported: List<Profile>,
        newId: () -> String = { UUID.randomUUID().toString() },
        /**
         * Batch D: only an encrypted backup may carry passwords,
         * and even then the caller passes the already
         * re-encrypted-for-this-device value. Plain backups keep
         * the old contract — a hand-crafted file cannot plant a
         * password.
         */
        keepPasswords: Boolean = false,
    ): ProfileMerge {
        val merged = existing.toMutableList()
        val knownIds = existing.mapTo(HashSet()) { it.id }
        val idMap = LinkedHashMap<String, String>()
        var added = 0
        for (profile in imported) {
            // Duplicate id inside the backup: first occurrence wins,
            // later rows still remap to that same final profile.
            idMap[profile.id]?.let { continue }
            val safeId = runCatching { UUID.fromString(profile.id).toString() }
                .getOrElse { newId() }
            idMap[profile.id] = safeId
            if (safeId !in knownIds) {
                // Passwords are never imported from a plain backup
                // (export strips them; a hand-crafted backup must
                // not plant one either). Encrypted backups opt in
                // via keepPasswords with device-re-encrypted values.
                merged.add(
                    profile.copy(
                        id = safeId,
                        passwordEnc = if (keepPasswords) {
                            profile.passwordEnc
                        } else {
                            ""
                        },
                        // Same rule for the MAG MAC: only an
                        // encrypted backup (re-encrypted for
                        // this device by the caller) may plant
                        // one; a plain backup never does.
                        stalkerMacEnc = if (keepPasswords) {
                            profile.stalkerMacEnc
                        } else {
                            ""
                        },
                    ),
                )
                knownIds.add(safeId)
                added++
            }
        }
        return ProfileMerge(merged, idMap, added)
    }

    /**
     * Final profile id for a saved row, or null when the row's
     * profile is unknown to both the backup and this device.
     * Rows stamped with a profile that already exists here (same
     * device restore) keep that id even if the backup omitted it.
     */
    fun remapProfileId(
        profileId: String,
        idMap: Map<String, String>,
        existingIds: Set<String>,
    ): String? = idMap[profileId]
        ?: profileId.takeIf { it in existingIds }

    fun remapFavorites(
        favorites: List<FavItem>,
        idMap: Map<String, String>,
        existingIds: Set<String>,
        viewers: ViewerRemap = ViewerRemap(),
    ): List<FavItem> = favorites.mapNotNull { fav ->
        remapProfileId(fav.profileId, idMap, existingIds)
            ?.let {
                fav.copy(
                    profileId = it,
                    viewerId = viewers.map(fav.viewerId, it),
                )
            }
    }

    fun remapHistory(
        history: List<HistoryItem>,
        idMap: Map<String, String>,
        existingIds: Set<String>,
        viewers: ViewerRemap = ViewerRemap(),
    ): List<HistoryItem> = history.mapNotNull { row ->
        remapProfileId(row.profileId, idMap, existingIds)
            ?.let {
                row.copy(
                    profileId = it,
                    viewerId = viewers.map(row.viewerId, it),
                )
            }
    }

    // ---- Complete backup (Batch D): every other profile-scoped
    // row remaps the same way, dropping unknown-profile orphans.

    fun remapContinue(
        rows: List<ContinueItem>,
        idMap: Map<String, String>,
        existingIds: Set<String>,
        viewers: ViewerRemap = ViewerRemap(),
    ): List<ContinueItem> = rows.mapNotNull { row ->
        remapProfileId(row.profileId, idMap, existingIds)
            ?.let {
                row.copy(
                    profileId = it,
                    viewerId = viewers.map(row.viewerId, it),
                )
            }
    }

    fun remapGroups(
        groups: List<FavGroup>,
        idMap: Map<String, String>,
        existingIds: Set<String>,
        viewers: ViewerRemap = ViewerRemap(),
    ): List<FavGroup> = groups.mapNotNull { group ->
        remapProfileId(group.profileId, idMap, existingIds)
            ?.let {
                group.copy(
                    profileId = it,
                    viewerId = viewers.map(group.viewerId, it),
                )
            }
    }

    fun remapTaste(
        rows: List<TasteEntry>,
        idMap: Map<String, String>,
        existingIds: Set<String>,
        viewers: ViewerRemap = ViewerRemap(),
    ): List<TasteEntry> = rows.mapNotNull { row ->
        remapProfileId(row.profileId, idMap, existingIds)
            ?.let {
                row.copy(
                    profileId = it,
                    viewerId = viewers.map(row.viewerId, it),
                )
            }
    }

    /**
     * How imported row viewer stamps land on this device.
     * Unstamped (legacy) rows belonged to the BACKUP's default
     * viewer for that server, so they are stamped with that
     * viewer's final id — never silently adopted by a
     * different default viewer already on this device. A
     * stamped row whose viewer is neither in the backup nor
     * already here falls back the same way instead of becoming
     * an unreachable orphan.
     */
    data class ViewerRemap(
        val viewerIdMap: Map<String, String> = emptyMap(),
        /** final server id -> final id of the backup's default viewer */
        val defaultByServer: Map<String, String> = emptyMap(),
        val existingViewerIds: Set<String> = emptySet(),
    ) {
        fun map(rowViewerId: String, finalServerId: String): String =
            when {
                rowViewerId.isBlank() ->
                    defaultByServer[finalServerId] ?: ""
                viewerIdMap.containsKey(rowViewerId) ->
                    viewerIdMap.getValue(rowViewerId)
                rowViewerId in existingViewerIds -> rowViewerId
                else -> defaultByServer[finalServerId] ?: ""
            }
    }

    data class ViewerMerge(
        val viewers: List<ViewerProfile>,
        val remap: ViewerRemap,
        val added: Int,
    )

    /**
     * Merge imported viewer profiles under their (remapped)
     * server profiles. Same id on the same server = same
     * viewer (kept as-is, never duplicated or overwritten);
     * same id on a different server, or a non-UUID id, gets a
     * fresh id. An imported default viewer only stays default
     * when the server has no default here yet — a server has
     * exactly one owner for legacy unstamped rows.
     */
    fun mergeViewers(
        existing: List<ViewerProfile>,
        imported: List<ViewerProfile>,
        serverIdMap: Map<String, String>,
        existingServerIds: Set<String>,
        newId: () -> String = { UUID.randomUUID().toString() },
    ): ViewerMerge {
        val merged = existing.toMutableList()
        val viewerIdMap = LinkedHashMap<String, String>()
        val defaultByServer = LinkedHashMap<String, String>()
        var added = 0
        for (raw in imported) {
            if (viewerIdMap.containsKey(raw.id)) continue
            val serverId = remapProfileId(
                raw.serverProfileId, serverIdMap, existingServerIds,
            ) ?: continue
            val clean = ViewerProfiles.sanitized(raw)
                ?: ViewerProfiles.sanitized(raw.copy(id = newId()))
                ?: continue
            val sameId = merged.firstOrNull { it.id == clean.id }
            if (sameId != null && sameId.serverProfileId == serverId) {
                viewerIdMap[raw.id] = sameId.id
                if (raw.isDefault) defaultByServer[serverId] = sameId.id
                continue
            }
            val finalId = if (sameId != null) newId() else clean.id
            val serverHasDefault = merged.any {
                it.serverProfileId == serverId && it.isDefault
            }
            val viewer = clean.copy(
                id = finalId,
                serverProfileId = serverId,
                isDefault = raw.isDefault && !serverHasDefault,
            )
            merged.add(viewer)
            viewerIdMap[raw.id] = finalId
            if (raw.isDefault) defaultByServer[serverId] = finalId
            added++
        }
        return ViewerMerge(
            viewers = merged,
            remap = ViewerRemap(
                viewerIdMap = viewerIdMap,
                defaultByServer = defaultByServer,
                existingViewerIds = existing.mapTo(HashSet()) { it.id },
            ),
            added = added,
        )
    }

    fun remapHidden(
        rows: List<HiddenCategory>,
        idMap: Map<String, String>,
        existingIds: Set<String>,
    ): List<HiddenCategory> = rows.mapNotNull { row ->
        remapProfileId(row.profileId, idMap, existingIds)
            ?.let { row.copy(profileId = it) }
    }

    fun remapReminders(
        rows: List<EpgReminder>,
        idMap: Map<String, String>,
        existingIds: Set<String>,
    ): List<EpgReminder> = rows.mapNotNull { row ->
        remapProfileId(row.profileId, idMap, existingIds)
            ?.let { row.copy(profileId = it) }
    }

    /**
     * Download metadata: fresh negative ids (the old device's ids
     * mean nothing here), storageUri cleared (the file itself is
     * not in the backup), profile remapped. Legacy entries with
     * no profile ("") are kept as-is.
     */
    fun remapDownloads(
        rows: List<DownloadEntry>,
        idMap: Map<String, String>,
        existingIds: Set<String>,
        nextId: () -> Long,
    ): List<DownloadEntry> = rows.mapNotNull { row ->
        val profileId = if (row.profileId.isBlank()) {
            ""
        } else {
            remapProfileId(row.profileId, idMap, existingIds)
                ?: return@mapNotNull null
        }
        row.copy(
            downloadId = nextId(),
            profileId = profileId,
            storageUri = "",
        )
    }

    /**
     * Merge existing + imported download metadata (audit
     * v1.2.226: the import path truncated the merged list to
     * 100, silently dropping entries past that). Existing rows
     * win on identity, imported rows append, and the result is
     * capped at the same [BackupLimits.MAX_DOWNLOADS] the rest
     * of the app enforces (entry creation also caps at 1000) —
     * never at 100.
     */
    fun mergeDownloads(
        existing: List<DownloadEntry>,
        imported: List<DownloadEntry>,
        cap: Int = BackupLimits.MAX_DOWNLOADS,
    ): List<DownloadEntry> {
        fun identity(entry: DownloadEntry): List<Any> = listOf(
            entry.profileId, entry.type, entry.itemId,
            entry.episodeId, entry.fileName,
        )
        val seen = HashSet<List<Any>>()
        val merged = ArrayList<DownloadEntry>()
        for (entry in existing + imported) {
            if (seen.add(identity(entry))) merged.add(entry)
            if (merged.size >= cap) break
        }
        return merged
    }
}

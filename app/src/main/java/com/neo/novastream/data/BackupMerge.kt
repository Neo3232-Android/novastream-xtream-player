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
                // Passwords are never imported (export strips them;
                // a hand-crafted backup must not plant one either).
                merged.add(profile.copy(id = safeId, passwordEnc = ""))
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
    ): List<FavItem> = favorites.mapNotNull { fav ->
        remapProfileId(fav.profileId, idMap, existingIds)
            ?.let { fav.copy(profileId = it) }
    }

    fun remapHistory(
        history: List<HistoryItem>,
        idMap: Map<String, String>,
        existingIds: Set<String>,
    ): List<HistoryItem> = history.mapNotNull { row ->
        remapProfileId(row.profileId, idMap, existingIds)
            ?.let { row.copy(profileId = it) }
    }
}

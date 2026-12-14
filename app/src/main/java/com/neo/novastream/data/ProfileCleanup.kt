package com.neo.novastream.data

/**
 * Pure orphan-sweep for profile deletion: every per-profile row in
 * every store is removed, other profiles' rows and legacy unstamped
 * downloads are kept. AppViewModel applies the result (saving each
 * list, cancelling reminder alarms, deleting owned download files,
 * clearing the catalog cache + cast index for the profile).
 */
object ProfileCleanup {

    data class Result(
        val favorites: List<FavItem>,
        val watchlist: List<FavItem>,
        val watched: List<FavItem>,
        val history: List<HistoryItem>,
        val continueWatching: List<ContinueItem>,
        val groups: List<FavGroup>,
        val hiddenCategories: List<HiddenCategory>,
        val reminders: List<EpgReminder>,
        val removedReminders: List<EpgReminder>,
        val castIndex: List<CastIndexEntry>,
        val downloads: List<DownloadEntry>,
        val removedDownloads: List<DownloadEntry>,
        val lastLiveKey: String,
        val clearHomeSnapshot: Boolean,
    )

    fun clean(
        profileId: String,
        favorites: List<FavItem>,
        watchlist: List<FavItem>,
        watched: List<FavItem>,
        history: List<HistoryItem>,
        continueWatching: List<ContinueItem>,
        groups: List<FavGroup>,
        hiddenCategories: List<HiddenCategory>,
        reminders: List<EpgReminder>,
        castIndex: List<CastIndexEntry>,
        downloads: List<DownloadEntry>,
        lastLiveKey: String,
        homeSnapshotProfileId: String,
    ): Result {
        val removedReminders = reminders.filter { it.profileId == profileId }
        val removedDownloads = downloads.filter {
            it.profileId.isNotBlank() && it.profileId == profileId
        }
        return Result(
            favorites = favorites.filter { it.profileId != profileId },
            watchlist = watchlist.filter { it.profileId != profileId },
            watched = watched.filter { it.profileId != profileId },
            history = history.filter { it.profileId != profileId },
            continueWatching = continueWatching.filter {
                it.profileId != profileId
            },
            groups = groups.filter { it.profileId != profileId },
            hiddenCategories = hiddenCategories.filter {
                it.profileId != profileId
            },
            reminders = reminders.filter { it.profileId != profileId },
            removedReminders = removedReminders,
            castIndex = castIndex.filter { it.profileId != profileId },
            downloads = downloads.filter {
                it.profileId.isBlank() || it.profileId != profileId
            },
            removedDownloads = removedDownloads,
            lastLiveKey = if (lastLiveKey.startsWith("$profileId|")) {
                ""
            } else {
                lastLiveKey
            },
            clearHomeSnapshot = homeSnapshotProfileId == profileId,
        )
    }
}

package com.neo.novastream.data

/** Episode-pack planning and exact offline-resume decisions. Pure. */
object DownloadPacks {
    enum class Kind { NEXT_3, NEXT_5, REST_OF_SEASON, UNWATCHED, WHOLE_SEASON }
    fun select(kind: Kind, episodes: List<Episode>, currentIndex: Int, watchedEpisodeIds: Set<String>): List<Episode> = when (kind) {
        Kind.NEXT_3 -> episodes.drop((currentIndex + 1).coerceAtLeast(0)).take(3)
        Kind.NEXT_5 -> episodes.drop((currentIndex + 1).coerceAtLeast(0)).take(5)
        Kind.REST_OF_SEASON -> {
            val season = episodes.getOrNull(currentIndex)?.season
            episodes.filterIndexed { i, e -> i >= currentIndex && (season == null || e.season == season) }
        }
        Kind.UNWATCHED -> episodes.filter { it.id !in watchedEpisodeIds }
        Kind.WHOLE_SEASON -> episodes
    }
    fun identity(profileId: String, itemId: String, episodeId: String, season: Int, episodeNum: Int): String =
        "$profileId|$itemId|${episodeId.ifBlank { "S${season}E${episodeNum}" }}"
    fun entryIdentity(entry: DownloadEntry): String =
        identity(entry.profileId, entry.itemId, entry.episodeId, entry.season, entry.episodeNum)
    fun resumeFor(entry: DownloadEntry, continuePositionMs: Long, continueUpdatedAt: Long): Long {
        val entryPos = if (entry.resumeDurationMs > 0 && entry.resumePositionMs > entry.resumeDurationMs * 0.95) 0L else entry.resumePositionMs
        return if (entry.resumeUpdatedAt >= continueUpdatedAt) entryPos else continuePositionMs
    }
    fun finished(positionMs: Long, durationMs: Long): Boolean =
        durationMs > 0 && positionMs > durationMs * 0.95
    fun packProgress(entries: List<DownloadEntry>, playableIds: Set<Long>): Pair<Int, Int> =
        entries.count { it.downloadId in playableIds } to entries.size
}

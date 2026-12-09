package com.neo.novastream.data

/**
 * Which episode the series-detail Play button starts (v1.2.20).
 *
 * Priority:
 *  1. Resume — the most recently updated Continue Watching entry for
 *     this series/profile whose episode still exists and is not
 *     finished; playback continues at its saved position.
 *  2. Resume from history — latest started-but-unfinished episode
 *     (v1.2.40) when no Continue entry survived (duration unknown,
 *     barely-started cleanup, save race on exit). History is
 *     recorded at playback start, so it must not by itself mark
 *     an episode watched or Play skips to the next episode.
 *  3. Play — the first unwatched episode in season/episode order
 *     (S1E1 for a fresh series). "Watched" = finished (or legacy)
 *     history entries titled "Series — S1 E2 Episode title".
 *     If every episode was watched, Play restarts at the first one.
 */
data class SeriesPlayTarget(
    val episode: Episode,
    val resumePositionMs: Long = 0L,
    /** Distinct seasons in the series (drives the Play label). */
    val seasonCount: Int = 1,
    /** True when this is the series' very first episode. */
    val isFirstEpisode: Boolean = false,
) {
    val isResume: Boolean get() = resumePositionMs > 0L

    /**
     * Button label:
     *  - Resume, multiple seasons: "Resume S1 E2 · 24:10".
     *  - Resume, one season: "Resume E2 · 24:10" (no season number).
     *  - First play, multiple seasons: "Play S1 E1".
     *  - First play, one season: just "Play".
     *  - Later unwatched episode: "Play S2 E3" (multi-season) or
     *    "Play E3" (one season — no redundant season number).
     */
    fun label(): String {
        val code = "S${episode.season} E${episode.episodeNum}"
        return when {
            isResume && seasonCount > 1 ->
                "Resume $code · ${formatPosition(resumePositionMs)}"
            isResume ->
                "Resume E${episode.episodeNum} · ${formatPosition(resumePositionMs)}"
            seasonCount > 1 -> "Play $code"
            isFirstEpisode -> "Play"
            else -> "Play E${episode.episodeNum}"
        }
    }

    companion object {
        fun formatPosition(ms: Long): String {
            val totalSec = (ms / 1000L).coerceAtLeast(0L)
            val h = totalSec / 3600
            val m = (totalSec % 3600) / 60
            val s = totalSec % 60
            return if (h > 0) {
                "%d:%02d:%02d".format(h, m, s)
            } else {
                "%d:%02d".format(m, s)
            }
        }
    }
}

object SeriesPlay {

    private val episodeCode = Regex("""[—-]\s*S(\d+)\s*E(\d+)""")

    fun target(
        seriesId: String,
        profileId: String,
        episodes: List<Episode>,
        continueWatching: List<ContinueItem>,
        history: List<HistoryItem>,
    ): SeriesPlayTarget? {
        if (episodes.isEmpty()) return null
        val ordered = episodes.sortedWith(
            compareBy<Episode> { it.season }.thenBy { it.episodeNum }
        )
        val byId = ordered.associateBy { it.id }
        val seasonCount = ordered.map { it.season }.distinct().size
        val firstId = ordered.first().id

        // 1) Resume the latest in-progress episode of this series.
        val resume = continueWatching
            .filter {
                it.profileId == profileId &&
                    it.type == ContentType.SERIES &&
                    it.itemId == seriesId &&
                    it.episodeId in byId &&
                    it.positionMs > 0L &&
                    (it.durationMs <= 0L ||
                        it.positionMs < it.durationMs * 0.95)
            }
            .maxByOrNull { it.updatedAt }
        if (resume != null) {
            return SeriesPlayTarget(
                episode = byId.getValue(resume.episodeId),
                resumePositionMs = resume.positionMs,
                seasonCount = seasonCount,
                isFirstEpisode = resume.episodeId == firstId,
            )
        }

        val seriesHistory = history.filter {
            it.profileId == profileId &&
                it.type == ContentType.SERIES &&
                it.itemId == seriesId
        }

        // 2) Started but unfinished (history progress) — resume the
        // same episode at its saved position, never skip ahead.
        val unfinished = seriesHistory
            .filter {
                it.finished == false && it.positionMs > 0L &&
                    (it.durationMs <= 0L ||
                        it.positionMs < it.durationMs * 0.95)
            }
            .maxByOrNull { it.watchedAt }
        if (unfinished != null) {
            val code = episodeCode.find(unfinished.name)
            val episode = code?.let { match ->
                ordered.firstOrNull {
                    it.season == match.groupValues[1].toInt() &&
                        it.episodeNum == match.groupValues[2].toInt()
                }
            }
            if (episode != null) {
                return SeriesPlayTarget(
                    episode = episode,
                    resumePositionMs = unfinished.positionMs,
                    seasonCount = seasonCount,
                    isFirstEpisode = episode.id == firstId,
                )
            }
        }

        // 3) First unwatched episode. Only finished (or legacy,
        // finished == null) history counts as watched.
        val watched = seriesHistory
            .filter { it.finished != false }
            .mapNotNull { entry ->
                episodeCode.find(entry.name)?.let { match ->
                    match.groupValues[1].toInt() to match.groupValues[2].toInt()
                }
            }
            .toSet()
        val next = ordered.firstOrNull {
            (it.season to it.episodeNum) !in watched
        } ?: ordered.first()
        return SeriesPlayTarget(
            episode = next,
            seasonCount = seasonCount,
            isFirstEpisode = next.id == firstId,
        )
    }
}

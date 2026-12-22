package com.neo.novastream.data

/**
 * Downloads grouped by title (v1.2.23 redesign): one poster card per
 * movie/series like Movies/Series; tapping opens a title-details
 * style page listing the downloaded episodes to play.
 *
 * Episode entries are titled "Series — S1 E6 Episode name" (see
 * playRequestForEpisode); movies carry the plain title.
 */
object DownloadGroups {

    data class Group(
        val key: String,
        val title: String,
        val type: ContentType,
        val itemId: String,
        val poster: String,
        val entries: List<DownloadEntry>,
    )

    private val episodeSuffix = Regex("""\s+—\s+S(\d+)\s+E(\d+)\b.*$""")

    /** Series title without the " — S# E# …" episode suffix. */
    fun baseTitle(entry: DownloadEntry): String =
        entry.title.replace(episodeSuffix, "").trim().ifBlank { entry.title }

    /** "S1 E6" label for an episode entry, null for movies. */
    fun episodeLabel(entry: DownloadEntry): String? =
        episodeSuffix.find(entry.title)?.let { m ->
            "S${m.groupValues[1]} E${m.groupValues[2]}"
        }

    /** Episode display name after the S/E marker, else full title. */
    fun episodeName(entry: DownloadEntry): String {
        val m = episodeSuffix.find(entry.title) ?: return entry.title
        val rest = entry.title.substring(m.range.first)
            .replace(Regex("""^\s+—\s+S\d+\s+E\d+\s*"""), "").trim()
        return rest.ifBlank { episodeLabel(entry) ?: entry.title }
    }

    /** (season, episode) from stored fields, else parsed from title. */
    fun seasonEpisode(entry: DownloadEntry): Pair<Int, Int> {
        if (entry.season > 0 || entry.episodeNum > 0) {
            return entry.season to entry.episodeNum
        }
        val m = episodeSuffix.find(entry.title) ?: return 0 to 0
        return (m.groupValues[1].toIntOrNull() ?: 0) to
            (m.groupValues[2].toIntOrNull() ?: 0)
    }

    /**
     * Group entries by title: same type+itemId when known, else same
     * base title. Episodes sort S/E ascending; groups keep newest
     * download first. [catalogPoster] resolves the real series/movie
     * poster (episode entries may carry a landscape still).
     */
    fun group(
        downloads: List<DownloadEntry>,
        catalogPoster: (DownloadEntry) -> String = { "" },
    ): List<Group> {
        val byKey = LinkedHashMap<String, MutableList<DownloadEntry>>()
        for (entry in downloads) {
            val key = if (entry.itemId.isNotBlank()) {
                "${entry.type}_${entry.itemId}"
            } else {
                "${entry.type}_${baseTitle(entry).lowercase()}"
            }
            byKey.getOrPut(key) { mutableListOf() }.add(entry)
        }
        return byKey.map { (key, entries) ->
            val first = entries.first()
            val sorted = entries.sortedWith(
                compareBy<DownloadEntry> { seasonEpisode(it).first }
                    .thenBy { seasonEpisode(it).second }
                    .thenByDescending { it.createdAt }
            )
            Group(
                key = key,
                title = baseTitle(first),
                type = first.type,
                itemId = first.itemId,
                poster = entries.firstNotNullOfOrNull {
                    catalogPoster(it).ifBlank { null }
                } ?: entries.firstNotNullOfOrNull { it.poster.ifBlank { null } }
                ?: "",
                entries = sorted,
            )
        }.sortedByDescending { g -> g.entries.maxOf { it.createdAt } }
    }
}

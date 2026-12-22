package com.neo.novastream.player

/**
 * Player settings preserved across an episode transition
 * (backlog D).
 *
 * Root cause this fixes: Screens keys PlayerScreen by
 * `url + title`, so Next/Previous/Auto-next destroys the whole
 * composition and builds a fresh player — playback speed fell
 * back to 1x, in-player subtitle size/delay/language reset,
 * chosen audio/subtitle tracks were forgotten, aspect ratio
 * reset. This session store survives that recomposition.
 *
 * Scope is one series (or one movie/live title): entering a
 * different title starts from settings defaults again, so a
 * speed/subtitle choice never leaks into unrelated content.
 * The external subtitle FILE is deliberately not carried to the
 * next episode (it would be the wrong episode's subtitles);
 * its language/size/delay are.
 *
 * Pure Kotlin, no Android/Compose types: unit-tested directly.
 */
data class PlayerSessionState(
    /** Series id for episodes; item id/title for other content. */
    val scopeKey: String = "",
    val speed: Float = 1f,
    /** AspectRatioFrameLayout resize mode int (0 = FIT). */
    val resizeMode: Int = 0,
    val subtitleSizeSp: Int = 0, // 0 = use settings default
    val subtitleDelayMs: Long = 0L,
    /** Subtitle search / external subtitle language code. */
    val subtitleLanguage: String = "",
    /** Chosen embedded audio track language ("" = no choice). */
    val audioTrackLanguage: String = "",
    /** Chosen embedded subtitle track language ("" = no choice). */
    val subtitleTrackLanguage: String = "",
    /** User explicitly turned subtitles Off. */
    val subtitlesOff: Boolean = false,
    /**
     * User applied an online subtitle in this series: the next
     * episode auto-searches and applies the same language
     * (Batch A). The previous episode's subtitle FILE is still
     * never carried over — only the intent + language are.
     * Cleared when the user picks Off or an embedded track.
     */
    val autoApplySubtitles: Boolean = false,
)

object PlayerSession {
    @Volatile
    var state: PlayerSessionState = PlayerSessionState()
        private set

    /**
     * State for [scopeKey]: the stored state if it belongs to
     * this title/series, otherwise a fresh state scoped to it.
     * Does not mutate the store; call [update] to persist.
     */
    fun forScope(scopeKey: String): PlayerSessionState =
        if (state.scopeKey == scopeKey && scopeKey.isNotBlank()) state
        else PlayerSessionState(scopeKey = scopeKey)

    fun update(scopeKey: String, transform: (PlayerSessionState) -> PlayerSessionState) {
        state = transform(forScope(scopeKey)).copy(scopeKey = scopeKey)
    }

    fun clear() {
        state = PlayerSessionState()
    }

    /** Scope key for a play request: series identity wins. */
    fun scopeKey(
        seriesId: String, itemId: String, title: String,
        type: String = "",
    ): String = type + "|" +
        seriesId.ifBlank { itemId }.ifBlank { title }

    /**
     * Index of the first track whose language matches [wanted]
     * (case-insensitive, primary subtag: "en-US" matches "en"),
     * or -1. Track languages come from Media3 Format.language,
     * which may be null/blank/"und".
     */
    fun matchTrackLanguage(languages: List<String?>, wanted: String): Int {
        val target = primarySubtag(wanted)
        if (target.isBlank() || target == "und") return -1
        return languages.indexOfFirst { primarySubtag(it.orEmpty()) == target }
    }

    /** One subtitle default everywhere: session > preferred > Auto=Arabic. */
    fun effectiveSubtitleLanguage(session: String, preferred: String): String =
        session.ifBlank { preferred }.ifBlank { "ar" }

    fun primarySubtag(language: String): String {
        val raw = language.trim().lowercase()
            .substringBefore('-').substringBefore('_')
        // ISO 639-2 track labels vs 639-1 settings/session codes.
        return when (raw) {
            "eng" -> "en"
            "ara" -> "ar"
            "fra", "fre" -> "fr"
            "deu", "ger" -> "de"
            "spa" -> "es"
            "ita" -> "it"
            "por" -> "pt"
            "rus" -> "ru"
            "tur" -> "tr"
            "hin" -> "hi"
            "urd" -> "ur"
            "fas", "per" -> "fa"
            "zho", "chi" -> "zh"
            "jpn" -> "ja"
            "kor" -> "ko"
            else -> raw
        }
    }
}

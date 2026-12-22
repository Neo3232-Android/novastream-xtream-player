package com.neo.novastream.data

import android.content.Intent

/**
 * App shortcuts + notification deep links (Batch D).
 *
 * Static launcher shortcuts (res/xml/shortcuts.xml), download
 * notification taps and EPG reminder "Watch" actions all land
 * on MainActivity with these extras; the ViewModel holds the
 * pending link and NovaApp applies it once the UI is ready
 * (and, for a reminder channel, once the catalog can resolve
 * it). Parsing is pure and unit-tested.
 */
data class DeepLink(
    /** Section name: HOME/LIVE/VOD/SERIES/SEARCH/DOWNLOADS/SETTINGS. */
    val section: String = "",
    /** Live channel id to play when the catalog resolves it. */
    val channelId: String = "",
) {
    companion object {
        const val EXTRA_SECTION = "com.neo.novastream.extra.SECTION"
        const val EXTRA_CHANNEL_ID = "com.neo.novastream.extra.CHANNEL_ID"

        val SECTIONS = setOf(
            "HOME", "LIVE", "VOD", "SERIES",
            "SEARCH", "DOWNLOADS", "SETTINGS",
        )

        /** Pure parse from raw extra values. */
        fun parse(section: String?, channelId: String?): DeepLink? {
            val cleanSection = section?.trim()?.uppercase()
                ?.takeIf { it in SECTIONS }.orEmpty()
            val cleanChannel = channelId?.trim().orEmpty()
            if (cleanSection.isEmpty() && cleanChannel.isEmpty()) {
                return null
            }
            return DeepLink(
                section = cleanSection.ifEmpty {
                    if (cleanChannel.isNotEmpty()) "LIVE" else ""
                },
                channelId = cleanChannel,
            )
        }

        fun fromIntent(intent: Intent?): DeepLink? = parse(
            intent?.getStringExtra(EXTRA_SECTION),
            intent?.getStringExtra(EXTRA_CHANNEL_ID),
        )

        /** Intent extras for opening [section] (shortcuts/notifications). */
        fun Intent.withDeepLink(
            section: String,
            channelId: String = "",
        ): Intent = apply {
            putExtra(EXTRA_SECTION, section)
            if (channelId.isNotBlank()) {
                putExtra(EXTRA_CHANNEL_ID, channelId)
            }
        }
    }
}

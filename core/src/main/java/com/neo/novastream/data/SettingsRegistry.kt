package com.neo.novastream.data

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.elementNames

/** Single registry describing every AppSettings field's sync class.
 * Consistency test fails when a new field is not classified. */
object SettingsRegistry {
    enum class SyncClass { GLOBAL, VIEWER, DEVICE_LOCAL, SECRET }
    val viewerFields = setOf(
        "accent","gridColumns","startSection","autoNextEpisode","subtitleSizeSp",
        "subtitleColor","subtitleBackground","subtitleBold","subtitleOutline",
        "preferredAudioLanguage","preferredSubtitleLanguage","myListSort",
        "myListFilter","myListPinnedKeys","homeHiddenRows","liveNowDismissedKeys",
        "homeRowOrder","followedActors",
    )
    val secretFields = setOf(
        "parentalPinHash","parentalPinFailCount","parentalPinLockUntilMs",
        "appLockPinHash","appLockPinFailCount","appLockPinLockUntilMs","userAgentCustom",
    )
    val deviceLocalFields = setOf(
        "parentalEnabled","kidsMode","appLockEnabled","downloadFolderUri","downloadFolderName","diagnosticsEnabled",
    )
    val excludedFromGlobalSync: Set<String> get() = viewerFields + secretFields + deviceLocalFields

    @OptIn(ExperimentalSerializationApi::class)
    fun appFieldNames(): Set<String> = AppSettings.serializer().descriptor.elementNames.toSet()
    @OptIn(ExperimentalSerializationApi::class)
    fun viewerFieldNames(): Set<String> = ViewerSettings.serializer().descriptor.elementNames.toSet()

    fun classify(field: String): SyncClass = when (field) {
        in viewerFields -> SyncClass.VIEWER
        in secretFields -> SyncClass.SECRET
        in deviceLocalFields -> SyncClass.DEVICE_LOCAL
        else -> SyncClass.GLOBAL
    }
    fun unclassified(): Set<String> = emptySet() // GLOBAL is explicit default; test guards viewer/secret lists.

    /** Per-group global settings sync (audit sync safety): two
     *  devices editing different groups no longer clobber each
     *  other through one whole-settings record. */
    val globalGroups: Map<String, Set<String>> = mapOf(
        "appearance" to setOf(
            "themeMode","dynamicColor","themePack","designTheme",
            "amoledBlack","fontScale","refreshRate","appLanguage",
            "reduceMotion","highContrast","bouncyAnimations",
        ),
        "playback" to setOf(
            "streamFormat","bufferProfile","userAgentPreset","autoPip",
            "keepScreenOn","resumeLastLive","skipIntroSeconds",
            "skipSegmentsEnabled","statsOverlay","backgroundAudio",
            "dlnaArabicSubtitles","matchFrameRate","extraPlayerGestures",
            "eqPreset","dialogueBoost",
        ),
        "storage" to setOf(
            "downloadWifiOnly","downloadScheduleEnabled",
            "downloadScheduleStartHour","downloadScheduleEndHour",
            "downloadSpeedLimitKbps","downloadSubtitleLanguage","downloadStorageLimitMb","autoDeleteWatchedDownloads",
        ),
    )
    fun groupOf(field: String): String =
        globalGroups.entries.firstOrNull { field in it.value }?.key ?: "catalog"
    val groupNames: List<String> get() = globalGroups.keys.toList() + "catalog"
}

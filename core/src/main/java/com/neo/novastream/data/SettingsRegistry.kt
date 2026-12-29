package com.neo.novastream.data

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.elementNames

/**
 * Single registry describing every AppSettings field's sync class.
 *
 * Exhaustive by construction (audit v1.2.226): every AppSettings
 * field is in exactly one of [globalFields], [viewerFields],
 * [secretFields] or [deviceLocalFields] — the consistency test
 * fails when a new AppSettings field is not classified.
 * [viewerOnlyFields] are ViewerSettings-only migration markers:
 * classified VIEWER for sync, but not AppSettings fields. A field that is not
 * classified (e.g. added tomorrow, possibly secret-shaped) is
 * DEVICE_LOCAL, never GLOBAL: unknown fields must not sync until
 * a human explicitly classifies them here.
 */
object SettingsRegistry {
    enum class SyncClass { GLOBAL, VIEWER, DEVICE_LOCAL, SECRET }

    /** Fields that sync in the global settings records. */
    val globalFields = setOf(
        "themeMode", "dynamicColor", "streamFormat", "bufferProfile",
        "userAgentPreset", "autoPip", "keepScreenOn", "bouncyAnimations",
        "themePack", "designTheme", "featuredCardStyle", "titleCardStyle",
        "amoledBlack", "fontScale",
        "dataSaver", "resumeLastLive", "skipIntroSeconds",
        "skipSegmentsEnabled",
        "statsOverlay", "backgroundAudio", "dlnaArabicSubtitles",
        "autoRefresh", "refreshRate", "appLanguage", "reduceMotion",
        "highContrast", "matchFrameRate", "extraPlayerGestures",
        "eqPreset", "dialogueBoost", "downloadWifiOnly",
        "downloadScheduleEnabled", "downloadScheduleStartHour",
        "downloadScheduleEndHour", "downloadSpeedLimitKbps",
        "downloadSubtitleLanguage", "downloadStorageLimitMb",
        "autoDeleteWatchedDownloads",
    )

    /** ViewerSettings-only fields (no AppSettings counterpart). */
    val viewerOnlyFields = setOf("accentDefaultVersion")

    val viewerFields = setOf(
        "accent", "gridColumns", "startSection", "autoNextEpisode",
        "subtitleSizeSp", "subtitleColor", "subtitleBackground",
        "subtitleBold", "subtitleOutline", "preferredAudioLanguage",
        "preferredSubtitleLanguage", "myListSort", "myListFilter",
        "myListPinnedKeys", "homeHiddenRows", "liveNowDismissedKeys",
        "homeRowOrder", "followedActors", "followedActorAlerts",
    ) + viewerOnlyFields

    val secretFields = setOf(
        "parentalPinHash", "parentalPinFailCount",
        "parentalPinLockUntilMs", "appLockPinHash",
        "appLockPinFailCount", "appLockPinLockUntilMs",
        "userAgentCustom",
    )

    val deviceLocalFields = setOf(
        "parentalEnabled", "kidsMode", "appLockEnabled",
        "downloadFolderUri", "downloadFolderName",
        "diagnosticsEnabled",
        // Stored-JSON schema version is this device's migration
        // state; another device's version must never overwrite it.
        "schemaVersion",
    )

    /** Every classified field, across all four classes. */
    val classifiedFields: Set<String>
        get() = globalFields + viewerFields + secretFields +
            deviceLocalFields

    /**
     * Fields kept out of the global sync records: viewer, secret,
     * device-local, and anything not yet classified.
     */
    val excludedFromGlobalSync: Set<String>
        get() = (viewerFields - viewerOnlyFields) + secretFields +
            deviceLocalFields + unclassified()

    @OptIn(ExperimentalSerializationApi::class)
    fun appFieldNames(): Set<String> =
        AppSettings.serializer().descriptor.elementNames.toSet()

    @OptIn(ExperimentalSerializationApi::class)
    fun viewerFieldNames(): Set<String> =
        ViewerSettings.serializer().descriptor.elementNames.toSet()

    /**
     * Unknown/unclassified fields are DEVICE_LOCAL (secret-safe):
     * they stay on this device until explicitly classified above.
     */
    fun classify(field: String): SyncClass = when (field) {
        in globalFields -> SyncClass.GLOBAL
        in viewerFields -> SyncClass.VIEWER
        in secretFields -> SyncClass.SECRET
        else -> SyncClass.DEVICE_LOCAL
    }

    /** AppSettings fields with no explicit classification yet. */
    fun unclassified(): Set<String> = appFieldNames() - classifiedFields

    /** Per-group global settings sync (audit sync safety): two
     *  devices editing different groups no longer clobber each
     *  other through one whole-settings record. The groups are
     *  exhaustive over [globalFields] and disjoint. */
    val globalGroups: Map<String, Set<String>> = mapOf(
        "appearance" to setOf(
            "themeMode", "dynamicColor", "themePack", "designTheme", "featuredCardStyle", "titleCardStyle",
            "amoledBlack", "fontScale", "refreshRate", "appLanguage",
            "reduceMotion", "highContrast", "bouncyAnimations",
        ),
        "playback" to setOf(
            "streamFormat", "bufferProfile", "userAgentPreset",
            "autoPip", "keepScreenOn", "resumeLastLive",
            "skipIntroSeconds",
            "skipSegmentsEnabled", "statsOverlay", "backgroundAudio",
            "dlnaArabicSubtitles", "matchFrameRate",
            "extraPlayerGestures", "eqPreset", "dialogueBoost",
        ),
        "storage" to setOf(
            "downloadWifiOnly", "downloadScheduleEnabled",
            "downloadScheduleStartHour", "downloadScheduleEndHour",
            "downloadSpeedLimitKbps", "downloadSubtitleLanguage",
            "downloadStorageLimitMb", "autoDeleteWatchedDownloads",
        ),
        "catalog" to setOf(
            "dataSaver", "autoRefresh",
        ),
    )

    fun groupOf(field: String): String =
        globalGroups.entries.firstOrNull { field in it.value }?.key
            ?: "catalog"

    val groupNames: List<String> get() = globalGroups.keys.toList()
}

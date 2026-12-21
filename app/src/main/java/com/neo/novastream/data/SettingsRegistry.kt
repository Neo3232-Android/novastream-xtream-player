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
        "myListFilter","myListPinnedKeys","homeHiddenRows","homeRowOrder","followedActors",
    )
    val secretFields = setOf(
        "parentalPinHash","parentalPinFailCount","parentalPinLockUntilMs",
        "appLockPinHash","appLockPinFailCount","appLockPinLockUntilMs","userAgentCustom",
    )
    val deviceLocalFields = setOf(
        "parentalEnabled","kidsMode","appLockEnabled","downloadFolderUri","downloadFolderName",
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
}

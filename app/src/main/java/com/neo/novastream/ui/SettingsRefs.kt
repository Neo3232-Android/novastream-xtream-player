package com.neo.novastream.ui

import androidx.compose.runtime.MutableState
import com.neo.novastream.data.BackupPreview
import com.neo.novastream.data.DownloadStorage

/**
 * Parameter object for the extracted settings groups / dialogs
 * (structural split, v1.2.211). Mutable properties are backed by
 * the exact same remembered state objects SettingsScreen owns, so
 * reads/writes and every visual behaviour are unchanged.
 */
internal class SettingsRefs(
    private val showPinSetupState: MutableState<Boolean>,
    private val showViewersState: MutableState<Boolean>,
    private val showPinDisableState: MutableState<Boolean>,
    private val showAppLockSetupState: MutableState<Boolean>,
    private val showAppLockDisableState: MutableState<Boolean>,
    private val healthResultState: MutableState<String?>,
    private val healthCheckingState: MutableState<Boolean>,
    private val customUaState: MutableState<String>,
    private val cacheBreakdownState: MutableState<com.neo.novastream.data.CacheBudget.Breakdown?>,
    private val cacheClearingState: MutableState<Boolean>,
    private val backupPreviewState: MutableState<BackupPreview?>,
    private val pendingImportTextState: MutableState<String?>,
    private val showExportPassphraseState: MutableState<Boolean>,
    private val showLicensesState: MutableState<Boolean>,
    private val licensesTextState: MutableState<String>,
    private val pendingExportPassphraseState: MutableState<String>,
    private val downloadSummaryState: MutableState<DownloadStorage.StorageSummary?>,
    val context: android.content.Context,
    val settingsScope: kotlinx.coroutines.CoroutineScope,
    val backgroundAudioPermission: androidx.activity.result.ActivityResultLauncher<String>,
    val exportLauncher: androidx.activity.result.ActivityResultLauncher<String>,
    val exportEncryptedLauncher: androidx.activity.result.ActivityResultLauncher<String>,
    val downloadFolderLauncher: androidx.activity.result.ActivityResultLauncher<android.net.Uri?>,
    val diagnosticsLauncher: androidx.activity.result.ActivityResultLauncher<String>,
    val importLauncher: androidx.activity.result.ActivityResultLauncher<Array<String>>,
) {
    var showPinSetup: Boolean
        get() = showPinSetupState.value
        set(value) { showPinSetupState.value = value }
    var showViewers: Boolean
        get() = showViewersState.value
        set(value) { showViewersState.value = value }
    var showPinDisable: Boolean
        get() = showPinDisableState.value
        set(value) { showPinDisableState.value = value }
    var showAppLockSetup: Boolean
        get() = showAppLockSetupState.value
        set(value) { showAppLockSetupState.value = value }
    var showAppLockDisable: Boolean
        get() = showAppLockDisableState.value
        set(value) { showAppLockDisableState.value = value }
    var healthResult: String?
        get() = healthResultState.value
        set(value) { healthResultState.value = value }
    var healthChecking: Boolean
        get() = healthCheckingState.value
        set(value) { healthCheckingState.value = value }
    var customUa: String
        get() = customUaState.value
        set(value) { customUaState.value = value }
    var cacheBreakdown: com.neo.novastream.data.CacheBudget.Breakdown?
        get() = cacheBreakdownState.value
        set(value) { cacheBreakdownState.value = value }
    var cacheClearing: Boolean
        get() = cacheClearingState.value
        set(value) { cacheClearingState.value = value }
    var backupPreview: BackupPreview?
        get() = backupPreviewState.value
        set(value) { backupPreviewState.value = value }
    var pendingImportText: String?
        get() = pendingImportTextState.value
        set(value) { pendingImportTextState.value = value }
    var showExportPassphrase: Boolean
        get() = showExportPassphraseState.value
        set(value) { showExportPassphraseState.value = value }
    var showLicenses: Boolean
        get() = showLicensesState.value
        set(value) { showLicensesState.value = value }
    var licensesText: String
        get() = licensesTextState.value
        set(value) { licensesTextState.value = value }
    var pendingExportPassphrase: String
        get() = pendingExportPassphraseState.value
        set(value) { pendingExportPassphraseState.value = value }
    var downloadSummary: DownloadStorage.StorageSummary?
        get() = downloadSummaryState.value
        set(value) { downloadSummaryState.value = value }
}

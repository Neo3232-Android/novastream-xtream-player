package com.neo.novastream.ui

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.SwitchDefaults
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.material.icons.filled.Description
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.neo.novastream.ui.R
import androidx.compose.ui.res.stringResource
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.MediaDownloads
import com.neo.novastream.data.BackupPreview
import com.neo.novastream.data.DownloadStorage
import com.neo.novastream.data.NetworkGate
import com.neo.novastream.data.CastMember
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.Catchup
import com.neo.novastream.data.Visibility
import com.neo.novastream.data.BufferProfile
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.DownloadEntry
import com.neo.novastream.data.DownloadGroups
import com.neo.novastream.data.Episode
import com.neo.novastream.data.EpisodeTitles
import com.neo.novastream.data.EpgProgram
import com.neo.novastream.data.PlayRequest
import com.neo.novastream.data.Profile
import com.neo.novastream.data.ProfileType
import com.neo.novastream.data.SeriesPlay
import com.neo.novastream.data.StartSection
import com.neo.novastream.data.StreamFormat
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.ImdbRatings
import com.neo.novastream.data.LoginDiagnostic
import com.neo.novastream.data.LoginDiagnostics
import com.neo.novastream.data.Discovery
import com.neo.novastream.data.MediumLater
import com.neo.novastream.data.Taste
import com.neo.novastream.data.LoginHtmlException
import com.neo.novastream.data.TmdbCast
import com.neo.novastream.data.TmdbRatings
import com.neo.novastream.data.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------- Detail

@Composable
fun SettingsScreen(vm: AppViewModel, slice: SettingsSlice, onProfiles: () -> Unit) {
    val context = LocalContext.current
    val settings = slice.settings
    // Hot downloads/progress slices: only Settings (summary
    // refresh, clear-row counts) and the Downloads screen
    // collect them, never the root.
    // Identity keys only: download progress ticks must not
    // recompose Settings (v1.2.217).
    val showPinSetupState = remember { mutableStateOf(false) }
    var showPinSetup by showPinSetupState
    val showViewersState = remember { mutableStateOf(false) }
    var showViewers by showViewersState
    val showPinDisableState = remember { mutableStateOf(false) }
    var showPinDisable by showPinDisableState
    val showAppLockSetupState = remember { mutableStateOf(false) }
    var showAppLockSetup by showAppLockSetupState
    val showAppLockDisableState = remember { mutableStateOf(false) }
    var showAppLockDisable by showAppLockDisableState
    val healthResultState = remember { mutableStateOf<String?>(null) }
    var healthResult by healthResultState
    val healthCheckingState = remember { mutableStateOf(false) }
    var healthChecking by healthCheckingState
    val settingsScope = rememberCoroutineScope()
    val customUaState = remember(settings.userAgentCustom) {
        mutableStateOf(settings.userAgentCustom)
    }
    var customUa by customUaState
    var settingsQuery by remember { mutableStateOf("") }
    // All groups collapsed on entering Settings (v1.2.71): nothing
    // opens automatically; search or the user's tap expands a group.
    var expandedSettingsGroup by remember { mutableStateOf<String?>(null) }
    var searchCollapsed by remember { mutableStateOf<Set<String>>(emptySet()) }
    // Honest cache sizes (Batch A): measured off-main only when
    // the Data group is actually open — never listed during
    // composition, never catalog-only numbers.
    val cacheBreakdownState = remember {
        mutableStateOf<com.neo.novastream.data.CacheBudget.Breakdown?>(null)
    }
    var cacheBreakdown by cacheBreakdownState
    val cacheClearingState = remember { mutableStateOf(false) }
    var cacheClearing by cacheClearingState
    // Batch D: backup preview + passphrase flows, download storage.
    val backupPreviewState = remember { mutableStateOf<BackupPreview?>(null) }
    var backupPreview by backupPreviewState
    val pendingImportTextState = remember { mutableStateOf<String?>(null) }
    var pendingImportText by pendingImportTextState
    val showExportPassphraseState = remember { mutableStateOf(false) }
    var showExportPassphrase by showExportPassphraseState
    val showLicensesState = remember { mutableStateOf(false) }
    var showLicenses by showLicensesState
    val licensesTextState = remember { mutableStateOf("") }
    var licensesText by licensesTextState
    LaunchedEffect(showLicenses) {
        if (showLicenses && licensesText.isBlank()) {
            licensesText = withContext(Dispatchers.IO) {
                runCatching {
                    listOf(
                        "licenses/README-ffmpeg.txt",
                        "licenses/NOTICE-media3-ffmpeg-decoder.txt",
                        "licenses/FFMPEG-LICENSE.md",
                        "licenses/COPYING.LGPLv2.1.txt",
                        "licenses/LICENSE-media3-ffmpeg-decoder.txt",
                    ).joinToString("\n\n----------------\n\n") { path ->
                        context.assets.open(path).bufferedReader()
                            .use { it.readText() }
                    }
                }.getOrDefault(
                    "FFmpeg is licensed under LGPL-2.1-or-later. " +
                        "Source: https://repo1.maven.org/maven2/" +
                        "io/put/media3-ffmpeg-decoder/1.11.1+2/" +
                        "media3-ffmpeg-decoder-1.11.1+2-" +
                        "ffmpeg-source.tar.xz"
                )
            }
        }
    }
    val pendingExportPassphraseState = remember { mutableStateOf("") }
    var pendingExportPassphrase by pendingExportPassphraseState
    val downloadSummaryState = remember {
        mutableStateOf<DownloadStorage.StorageSummary?>(null)
    }
    var downloadSummary by downloadSummaryState
    val downloadsGroupOpen = if (settingsQuery.isBlank()) {
        expandedSettingsGroup == "downloads"
    } else {
        settingsGroupVisible(
            settingsQuery, SETTINGS_KEYWORDS.getValue("downloads"),
        ) && "downloads" !in searchCollapsed
    }
    // v1.2.222: collect only while Downloads group open.
    val downloadedFlow = remember(downloadsGroupOpen) {
        if (downloadsGroupOpen) vm.downloadedKeys
        else kotlinx.coroutines.flow.flowOf(emptySet<String>())
    }
    val downloadedKeys by downloadedFlow
        .collectAsStateWithLifecycle(emptySet())
    LaunchedEffect(downloadsGroupOpen, downloadedKeys) {
        if (downloadsGroupOpen) {
            downloadSummary = runCatching {
                vm.downloadStorageSummary()
            }.getOrNull()
        }
    }
    val dataGroupOpen = if (settingsQuery.isBlank()) {
        expandedSettingsGroup == "data"
    } else {
        settingsGroupVisible(
            settingsQuery, SETTINGS_KEYWORDS.getValue("data"),
        ) && "data" !in searchCollapsed
    }
    LaunchedEffect(dataGroupOpen) {
        if (dataGroupOpen) {
            cacheBreakdown = runCatching { vm.cacheBreakdown() }.getOrNull()
        }
    }

    // Background-audio notification permission (opt-in toggle).
    val backgroundAudioPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(vm.exportBackup().toByteArray(Charsets.UTF_8))
                }
                NovaToast.makeText(context, "Backup exported (no passwords)", NovaToast.LENGTH_LONG).show()
            }.onFailure {
                NovaToast.makeText(context, "Export failed", NovaToast.LENGTH_SHORT).show()
            }
        }
    }
    val exportEncryptedLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val passphrase = pendingExportPassphrase
        pendingExportPassphrase = ""
        if (uri != null && passphrase.isNotEmpty()) {
            settingsScope.launch {
                val ok = runCatching {
                    val text = vm.exportBackupEncrypted(passphrase)
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)
                            ?.use { out ->
                                out.write(text.toByteArray(Charsets.UTF_8))
                            } ?: error("no output")
                    }
                    true
                }.getOrDefault(false)
                NovaToast.makeText(
                    context,
                    if (ok) {
                        "Encrypted backup exported (passwords included)"
                    } else {
                        "Export failed"
                    },
                    NovaToast.LENGTH_LONG,
                ).show()
            }
        }
    }
    // SAF download folder picker (Batch D): persistable grant so
    // finished downloads can move there across restarts.
    val downloadFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            val granted = runCatching {
                context.contentResolver
                    .takePersistableUriPermission(uri, flags)
                true
            }.getOrDefault(false)
            if (granted) {
                settingsScope.launch {
                    val name = withContext(Dispatchers.IO) {
                        DownloadStorage.displayName(context, uri)
                    }
                    vm.setDownloadFolder(
                        uri.toString(),
                        name.ifBlank { "Chosen folder" },
                    )
                    NovaToast.makeText(
                        context,
                        "Downloads will save to " +
                            name.ifBlank { "the chosen folder" },
                        NovaToast.LENGTH_LONG,
                    ).show()
                }
            } else {
                NovaToast.makeText(
                    context, "Couldn't keep access to that folder",
                    NovaToast.LENGTH_LONG,
                ).show()
            }
        }
    }
    val diagnosticsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(
                        vm.diagnosticsExport().toByteArray(Charsets.UTF_8)
                    )
                }
                NovaToast.makeText(
                    context,
                    "Diagnostics exported (no credentials or URLs)",
                    NovaToast.LENGTH_LONG,
                ).show()
            }.onFailure {
                NovaToast.makeText(
                    context, "Export failed", NovaToast.LENGTH_SHORT,
                ).show()
            }
        }
    }
    val bridgeDebugLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            settingsScope.launch {
                val ok = runCatching {
                    val text = withContext(Dispatchers.Default) {
                        vm.bridgeDebugExport()
                    }
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)
                            ?.use { out ->
                                out.write(text.toByteArray(Charsets.UTF_8))
                            } ?: error("no output")
                    }
                    true
                }.getOrDefault(false)
                NovaToast.makeText(
                    context,
                    if (ok) {
                        "Safe debug report saved (no credentials or URLs)"
                    } else {
                        "Export failed"
                    },
                    NovaToast.LENGTH_LONG,
                ).show()
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            // Read + import off the UI thread and toast only after
            // the import's saves have actually completed (audit
            // v1.2.83: success used to be reported before the async
            // import even ran, and the file was read on main).
            settingsScope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        readImportTextCapped(
                            context.contentResolver
                                .openInputStream(uri),
                            MAX_BACKUP_IMPORT_BYTES,
                        )
                    }.getOrDefault("")
                }
                if (text.isBlank()) {
                    NovaToast.makeText(
                        context, "Import failed", NovaToast.LENGTH_SHORT,
                    ).show()
                    return@launch
                }
                // Batch D: preview before anything is merged;
                // encrypted backups ask for the passphrase first.
                if (vm.isEncryptedBackup(text)) {
                    pendingImportText = text
                } else {
                    vm.previewBackup(text)
                        .onSuccess { backupPreview = it }
                        .onFailure {
                            NovaToast.makeText(
                                context, it.message, NovaToast.LENGTH_LONG,
                            ).show()
                        }
                }
            }
        }
    }

    val refs = remember(
        context, settingsScope, customUaState,
        backgroundAudioPermission, exportLauncher,
        exportEncryptedLauncher, downloadFolderLauncher,
        diagnosticsLauncher, importLauncher,
    ) {
        SettingsRefs(
        showPinSetupState = showPinSetupState,
        showViewersState = showViewersState,
        showPinDisableState = showPinDisableState,
        showAppLockSetupState = showAppLockSetupState,
        showAppLockDisableState = showAppLockDisableState,
        healthResultState = healthResultState,
        healthCheckingState = healthCheckingState,
        customUaState = customUaState,
        cacheBreakdownState = cacheBreakdownState,
        cacheClearingState = cacheClearingState,
        backupPreviewState = backupPreviewState,
        pendingImportTextState = pendingImportTextState,
        showExportPassphraseState = showExportPassphraseState,
        showLicensesState = showLicensesState,
        licensesTextState = licensesTextState,
        pendingExportPassphraseState = pendingExportPassphraseState,
        downloadSummaryState = downloadSummaryState,
        context = context,
        settingsScope = settingsScope,
        backgroundAudioPermission = backgroundAudioPermission,
        exportLauncher = exportLauncher,
        exportEncryptedLauncher = exportEncryptedLauncher,
        downloadFolderLauncher = downloadFolderLauncher,
        diagnosticsLauncher = diagnosticsLauncher,
            importLauncher = importLauncher,
        )
    }
    val settingsListState =
        androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(settingsListState) {
        androidx.compose.runtime.snapshotFlow {
            settingsListState.isScrollInProgress
        }.collect { ScrollGate.setSource("settings", it) }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { ScrollGate.setSource("settings", false) }
    }
    LazyColumn(
        state = settingsListState,
        modifier = Modifier.fillMaxSize(),
        // Scaffold padding already ends this list above the floating
        // bottom nav, so bottom only needs the same 18.dp breathing
        // room as the other edges. The old 112.dp double-counted the
        // nav height and left a huge blank gap after About (v1.2.78).
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineLarge.copy(fontSize = 36.sp, lineHeight = 40.sp),
                    fontWeight = FontWeight.ExtraBold,
                )
                Box(
                    Modifier
                        .width(54.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(NovaColors.accentGradient)
                )
            }
        }
        item {
            SettingsSearchField(
                value = settingsQuery,
                onValueChange = { settingsQuery = it },
            )
        }
        if (settingsGroupVisible(
                settingsQuery,
                "manage profiles profile server account connected viewer viewers who watching kids teen maturity avatar switch " +
                    (slice.activeProfile?.name?.lowercase() ?: ""),
            )
        ) {
            // One smart Profiles entry (v1.2.139): viewers and
            // server accounts were two confusing cards. This one
            // opens Who's watching, with Server profiles inside.
            item(key = "profiles", contentType = "group") {
                SettingsGroupCard(
                    title = L10n.t("Profiles"),
                    subtitle = listOfNotNull(
                        slice.activeViewer?.let {
                            "${it.name} • ${maturityLabel(it.maturity)}"
                        },
                        slice.activeProfile?.let { "${it.name} • Connected" },
                    ).joinToString("  ·  ").ifBlank { "Who's watching" },
                    icon = "profile",
                    expanded = false,
                    onToggle = { showViewers = true },
                ) {}
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("appearance"))) {
            item(key = "appearance", contentType = "group") {
                SettingsGroupCard(
                    title = stringResource(R.string.settings_appearance),
                    subtitle = stringResource(R.string.settings_appearance_subtitle),
                    icon = "appearance",
                    expanded = if (settingsQuery.isBlank()) expandedSettingsGroup == "appearance" else "appearance" !in searchCollapsed,
                    onToggle = {
                        if (settingsQuery.isBlank()) {
                            expandedSettingsGroup =
                                if (expandedSettingsGroup == "appearance") null else "appearance"
                        } else {
                            searchCollapsed = if ("appearance" in searchCollapsed)
                                searchCollapsed - "appearance" else searchCollapsed + "appearance"
                        }
                    },
                ) {
                SettingsAppearanceGroup(vm, settings, refs)
                }
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("playback"))) {
            item(key = "playback", contentType = "group") {
                SettingsGroupCard(
                    title = L10n.t("Playback"),
                    subtitle = "Buffer • format • user agent",
                    icon = "playback",
                    expanded = if (settingsQuery.isBlank()) expandedSettingsGroup == "playback" else "playback" !in searchCollapsed,
                    onToggle = {
                        if (settingsQuery.isBlank()) {
                            expandedSettingsGroup =
                                if (expandedSettingsGroup == "playback") null else "playback"
                        } else {
                            searchCollapsed = if ("playback" in searchCollapsed)
                                searchCollapsed - "playback" else searchCollapsed + "playback"
                        }
                    },
                ) {
                SettingsPlaybackGroup(vm, settings, refs)
                }
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("sync"))) {
            item(key = "sync", contentType = "group") {
                SyncBridgeCard(
                    vm = vm,
                    expanded = if (settingsQuery.isBlank()) expandedSettingsGroup == "sync" else "sync" !in searchCollapsed,
                    onToggle = {
                        if (settingsQuery.isBlank()) {
                            expandedSettingsGroup =
                                if (expandedSettingsGroup == "sync") null else "sync"
                        } else {
                            searchCollapsed = if ("sync" in searchCollapsed)
                                searchCollapsed - "sync" else searchCollapsed + "sync"
                        }
                    },
                    onDebugExport = {
                        bridgeDebugLauncher.launch(
                            "streamora-debug-report.json",
                        )
                    },
                )
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("catalog"))) {
            item(key = "catalog", contentType = "group") {
                SettingsGroupCard(
                    title = "Catalog refresh",
                    subtitle = "Auto-refresh • server health",
                    icon = "catalog",
                    expanded = if (settingsQuery.isBlank()) expandedSettingsGroup == "catalog" else "catalog" !in searchCollapsed,
                    onToggle = {
                        if (settingsQuery.isBlank()) {
                            expandedSettingsGroup =
                                if (expandedSettingsGroup == "catalog") null else "catalog"
                        } else {
                            searchCollapsed = if ("catalog" in searchCollapsed)
                                searchCollapsed - "catalog" else searchCollapsed + "catalog"
                        }
                    },
                ) {
                SettingsCatalogGroup(vm, slice, settings, refs)
                }
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("downloads"))) {
            item(key = "downloads", contentType = "group") {
                SettingsGroupCard(
                    title = "Downloads & storage",
                    subtitle = "Folder • Wi-Fi only • schedule • speed",
                    icon = "downloads",
                    expanded = if (settingsQuery.isBlank()) expandedSettingsGroup == "downloads" else "downloads" !in searchCollapsed,
                    onToggle = {
                        if (settingsQuery.isBlank()) {
                            expandedSettingsGroup =
                                if (expandedSettingsGroup == "downloads") null else "downloads"
                        } else {
                            searchCollapsed = if ("downloads" in searchCollapsed)
                                searchCollapsed - "downloads" else searchCollapsed + "downloads"
                        }
                    },
                ) {
                SettingsDownloadsGroup(vm, settings, refs)
                }
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("extras"))) {
            item(key = "extras", contentType = "group") {
                SettingsGroupCard(
                    title = "Player extras",
                    subtitle = "Subtitles • audio • Skip Intro",
                    icon = "extras",
                    expanded = if (settingsQuery.isBlank()) expandedSettingsGroup == "extras" else "extras" !in searchCollapsed,
                    onToggle = {
                        if (settingsQuery.isBlank()) {
                            expandedSettingsGroup =
                                if (expandedSettingsGroup == "extras") null else "extras"
                        } else {
                            searchCollapsed = if ("extras" in searchCollapsed)
                                searchCollapsed - "extras" else searchCollapsed + "extras"
                        }
                    },
                ) {
                SettingsExtrasGroup(vm, settings)
                }
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("security"))) {
            item(key = "security", contentType = "group") {
                SettingsGroupCard(
                    title = L10n.t("Security & kids"),
                    subtitle = "PIN • parental • kids mode",
                    icon = "security",
                    expanded = if (settingsQuery.isBlank()) expandedSettingsGroup == "security" else "security" !in searchCollapsed,
                    onToggle = {
                        if (settingsQuery.isBlank()) {
                            expandedSettingsGroup =
                                if (expandedSettingsGroup == "security") null else "security"
                        } else {
                            searchCollapsed = if ("security" in searchCollapsed)
                                searchCollapsed - "security" else searchCollapsed + "security"
                        }
                    },
                ) {
                SettingsSecurityGroup(vm, settings, refs)
                }
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("data"))) {
            item(key = "data", contentType = "group") {
                SettingsGroupCard(
                    title = L10n.t("Data & backup"),
                    subtitle = "Cache • history • export / import",
                    icon = "data",
                    expanded = if (settingsQuery.isBlank()) expandedSettingsGroup == "data" else "data" !in searchCollapsed,
                    onToggle = {
                        if (settingsQuery.isBlank()) {
                            expandedSettingsGroup =
                                if (expandedSettingsGroup == "data") null else "data"
                        } else {
                            searchCollapsed = if ("data" in searchCollapsed)
                                searchCollapsed - "data" else searchCollapsed + "data"
                        }
                    },
                ) {
                SettingsDataGroup(vm, slice, refs)
                }
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("about"))) {
            item(key = "about", contentType = "group") {
                SettingsGroupCard(
                    title = "About",
                    subtitle = "Version • check for updates",
                    icon = "about",
                    expanded = if (settingsQuery.isBlank()) expandedSettingsGroup == "about" else "about" !in searchCollapsed,
                    onToggle = {
                        if (settingsQuery.isBlank()) {
                            expandedSettingsGroup =
                                if (expandedSettingsGroup == "about") null else "about"
                        } else {
                            searchCollapsed = if ("about" in searchCollapsed)
                                searchCollapsed - "about" else searchCollapsed + "about"
                        }
                    },
                ) {
                SettingsAboutGroup(vm, refs)
                }
            }
        }

        if (settingsQuery.isNotBlank() && !settingsAnyVisible(settingsQuery, slice.activeProfile?.name ?: "")) {
            item(key = "none", contentType = "group") {
                SettingsGroupCard(
                    title = "No settings found",
                    subtitle = "Try “buffer”, “theme” or “PIN”",
                    icon = "about",
                    expanded = false,
                    onToggle = { settingsQuery = "" },
                ) {}
            }
        }
    }

    SettingsDialogs(vm, slice, onProfiles, refs)
}


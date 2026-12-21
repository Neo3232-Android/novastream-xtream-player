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
import com.neo.novastream.R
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
fun SettingsScreen(vm: AppViewModel, state: UiState, onProfiles: () -> Unit) {
    val context = LocalContext.current
    val settings = state.settings
    // Hot downloads/progress slices: only Settings (summary
    // refresh, clear-row counts) and the Downloads screen
    // collect them, never the root.
    val downloadsState by vm.downloadsState.collectAsStateWithLifecycle()
    val progress by vm.progressState.collectAsStateWithLifecycle()
    var showPinSetup by remember { mutableStateOf(false) }
    var showViewers by remember { mutableStateOf(false) }
    var showPinDisable by remember { mutableStateOf(false) }
    var showAppLockSetup by remember { mutableStateOf(false) }
    var showAppLockDisable by remember { mutableStateOf(false) }
    var healthResult by remember { mutableStateOf<String?>(null) }
    var healthChecking by remember { mutableStateOf(false) }
    val settingsScope = rememberCoroutineScope()
    var customUa by remember(settings.userAgentCustom) {
        mutableStateOf(settings.userAgentCustom)
    }
    var settingsQuery by remember { mutableStateOf("") }
    // All groups collapsed on entering Settings (v1.2.71): nothing
    // opens automatically; search or the user's tap expands a group.
    var expandedSettingsGroup by remember { mutableStateOf<String?>(null) }
    var searchCollapsed by remember { mutableStateOf<Set<String>>(emptySet()) }
    // Honest cache sizes (Batch A): measured off-main only when
    // the Data group is actually open — never listed during
    // composition, never catalog-only numbers.
    var cacheBreakdown by remember {
        mutableStateOf<com.neo.novastream.data.CacheBudget.Breakdown?>(null)
    }
    var cacheClearing by remember { mutableStateOf(false) }
    // Batch D: backup preview + passphrase flows, download storage.
    var backupPreview by remember { mutableStateOf<BackupPreview?>(null) }
    var pendingImportText by remember { mutableStateOf<String?>(null) }
    var showExportPassphrase by remember { mutableStateOf(false) }
    var showLicenses by remember { mutableStateOf(false) }
    var licensesText by remember { mutableStateOf("") }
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
    var pendingExportPassphrase by remember { mutableStateOf("") }
    var downloadSummary by remember {
        mutableStateOf<DownloadStorage.StorageSummary?>(null)
    }
    val downloadsGroupOpen = if (settingsQuery.isBlank()) {
        expandedSettingsGroup == "downloads"
    } else {
        settingsGroupVisible(
            settingsQuery, SETTINGS_KEYWORDS.getValue("downloads"),
        ) && "downloads" !in searchCollapsed
    }
    LaunchedEffect(downloadsGroupOpen, downloadsState.downloads) {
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

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        // Scaffold padding already ends this list above the floating
        // bottom nav, so bottom only needs the same 18.dp breathing
        // room as the other edges. The old 112.dp double-counted the
        // nav height and left a huge blank gap after About (v1.2.78).
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 18.dp),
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
                "Manage profiles profile server account connected viewer viewers who watching kids teen maturity avatar switch " +
                    (state.activeProfile?.name ?: ""),
            )
        ) {
            // One smart Profiles entry (v1.2.139): viewers and
            // server accounts were two confusing cards. This one
            // opens Who's watching, with Server profiles inside.
            item(key = "profiles") {
                SettingsGroupCard(
                    title = "Profiles",
                    subtitle = listOfNotNull(
                        state.activeViewer?.let {
                            "${it.name} • ${maturityLabel(it.maturity)}"
                        },
                        state.activeProfile?.let { "${it.name} • Connected" },
                    ).joinToString("  ·  ").ifBlank { "Who's watching" },
                    icon = "profile",
                    expanded = false,
                    onToggle = { showViewers = true },
                ) {}
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("appearance"))) {
            item(key = "appearance") {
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
        Column(
            modifier = Modifier,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Live preview: mini mock in the current design /
            // accent, updates as choices change below.
            AppearanceLivePreview(settings)
            ExtrasSectionHeader("Design")
            Text(stringResource(R.string.settings_design_theme), style = MaterialTheme.typography.bodyLarge)
            FadeEdgeChipRow {
                AppSettings.DESIGN_THEMES.forEach { design ->
                    NovaChip(design, settings.designTheme == design) {
                        vm.updateSettings { it.copy(designTheme = design) }
                    }
                }
            }
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            ExtrasSectionHeader("Motion & access")
            SettingsSwitch(
                title = stringResource(R.string.settings_bouncy_animations),
                subtitle = if (settings.dataSaver) stringResource(R.string.settings_bouncy_paused_data_saver) else "",
                checked = settings.bouncyAnimations,
                onChecked = { v -> vm.updateSettings { it.copy(bouncyAnimations = v) } },
            )
            SettingsSwitch(
                title = "Reduce motion",
                subtitle = "Calmer animation everywhere",
                checked = settings.reduceMotion,
                onChecked = { v -> vm.updateSettings { it.copy(reduceMotion = v) } },
            )
            SettingsSwitch(
                title = "High contrast",
                subtitle = "Stronger text and borders",
                checked = settings.highContrast,
                onChecked = { v -> vm.updateSettings { it.copy(highContrast = v) } },
            )
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            ExtrasSectionHeader("Language")
            Text(stringResource(R.string.app_language), style = MaterialTheme.typography.bodyLarge)
            Text(
                "Core screens follow this; some labels stay English.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FadeEdgeChipRow {
                MediumLater.APP_LANGUAGES.forEach { (code, label) ->
                    NovaChip(label, settings.appLanguage == code) {
                        vm.updateSettings { it.copy(appLanguage = code) }
                        // Per-app language (Android 13+ framework).
                        if (android.os.Build.VERSION.SDK_INT >= 33) {
                            runCatching {
                                val localeManager = context.getSystemService(
                                    android.app.LocaleManager::class.java
                                )
                                localeManager.applicationLocales =
                                    if (code.isBlank()) {
                                        android.os.LocaleList
                                            .getEmptyLocaleList()
                                    } else {
                                        android.os.LocaleList.forLanguageTags(code)
                                    }
                            }
                        }
                    }
                }
            }
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            ExtrasSectionHeader("Colors")
            Text(
                "Nebula Silk: glowy aurora artwork. Aurora: " +
                    "glass, moving lights. Classic: previous look.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ThemeMode.entries.forEach { mode ->
                    NovaChip(
                        label = stringResource(
                            when (mode) {
                                ThemeMode.SYSTEM -> R.string.settings_theme_system
                                ThemeMode.DARK -> R.string.settings_theme_dark
                                ThemeMode.LIGHT -> R.string.settings_theme_light
                            }
                        ),
                        selected = settings.themeMode == mode,
                        onClick = { vm.updateSettings { it.copy(themeMode = mode) } },
                    )
                }
            }
            Text(stringResource(R.string.accent_highlights), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(R.string.settings_accent_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // All six swatches fit the card width (screenshot:
            // the 6th was cut off at the card edge): size derives
            // from available width, capped at 52dp, never clipped.
            androidx.compose.foundation.layout.BoxWithConstraints(
                modifier = Modifier.fillMaxWidth(),
            ) {
                val swatch = minOf(
                    52.dp,
                    (maxWidth - 8.dp * (AppSettings.ACCENTS.size - 1)) /
                        AppSettings.ACCENTS.size,
                )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(vertical = 4.dp),
            ) {
                AppSettings.ACCENTS.forEach { accent ->
                    val accentLabel = stringResource(
                        R.string.a11y_accent,
                        accent.replaceFirstChar { c -> c.uppercase() },
                    )
                    Box(
                        modifier = Modifier
                            .size(swatch)
                            .semantics {
                                contentDescription = accentLabel
                            }
                            .clip(CircleShape)
                            .background(
                                androidx.compose.ui.graphics.Brush.linearGradient(
                                    NovaColors.accentTrio(accent)
                                )
                            )
                            .selectable(
                                selected = settings.accent == accent && !settings.dynamicColor,
                                role = Role.RadioButton,
                            ) {
                                // Independent axes (v1.2.75): accent =
                                // highlights, theme pack = surfaces.
                                // Picking an accent never resets the
                                // pack; it only replaces dynamic
                                // wallpaper highlights.
                                vm.updateSettings {
                                    it.copy(accent = accent, dynamicColor = false)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (settings.accent == accent && !settings.dynamicColor) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = Color.White,
                            )
                        }
                    }
                }
            }
            }
            SettingsSwitch(
                title = "Wallpaper colors",
                subtitle = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S)
                    stringResource(R.string.settings_dynamic_color_subtitle)
                else stringResource(R.string.settings_dynamic_color_needs_android12),
                checked = settings.dynamicColor,
                onChecked = { v -> vm.updateSettings { it.copy(dynamicColor = v) } },
            )
            Text(stringResource(R.string.settings_refresh_rate), style = MaterialTheme.typography.bodyLarge)
            // Real read-back from the display, refreshed every second.
            var hzInfo by remember { mutableStateOf(0f to 0f) }
            LaunchedEffect(settings.refreshRate) {
                while (true) {
                    hzInfo = (context as? android.app.Activity)
                        ?.let { RefreshRate.info(it) } ?: (0f to 0f)
                    kotlinx.coroutines.delay(1000)
                }
            }
            Text(
                if (hzInfo.first > 0f) {
                    String.format(java.util.Locale.US,
                        "Now running at %.0fHz · panel max %.0fHz at this resolution",
                        hzInfo.first, hzInfo.second) +
                        if (hzInfo.first < hzInfo.second - 1f &&
                            settings.refreshRate == "Auto"
                        ) " (device may cap it in display settings)" else ""
                } else {
                    "Auto uses your panel's highest rate (120/90Hz if available)."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FadeEdgeChipRow {
                listOf("Auto", "120", "90", "60").forEach { option ->
                    NovaChip(
                        if (option == "Auto") "Auto (max)" else "${option}Hz",
                        settings.refreshRate == option,
                    ) { vm.updateSettings { it.copy(refreshRate = option) } }
                }
            }
            Text(stringResource(R.string.surface_style), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(R.string.settings_theme_pack_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FadeEdgeChipRow {
                AppSettings.THEME_PACKS.forEach { pack ->
                    NovaChip(pack, settings.themePack == pack) {
                        vm.updateSettings { it.copy(themePack = pack) }
                    }
                }
            }
            SettingsSwitch(
                title = stringResource(R.string.settings_amoled),
                subtitle = stringResource(R.string.settings_amoled_subtitle),
                checked = settings.amoledBlack,
                onChecked = { v -> vm.updateSettings { it.copy(amoledBlack = v) } },
            )
            SettingsSwitch(
                title = stringResource(R.string.settings_data_saver),
                subtitle = stringResource(R.string.settings_data_saver_subtitle),
                checked = settings.dataSaver,
                onChecked = { v -> vm.updateSettings { it.copy(dataSaver = v) } },
            )
            // Local slider state, commit on release only (v1.2.29):
            // writing settings per tick persisted to DataStore and
            // recomposed the whole app (new typography) every tick.
            var fontScaleLocal by remember(settings.fontScale) {
                mutableFloatStateOf(settings.fontScale)
            }
            Text(
                stringResource(R.string.settings_font_size, (fontScaleLocal * 100).toInt()),
                style = MaterialTheme.typography.bodyLarge,
            )
            NovaSlider(
                value = fontScaleLocal,
                onValueChange = { v -> fontScaleLocal = v },
                onValueChangeFinished = {
                    vm.updateSettings { it.copy(fontScale = fontScaleLocal) }
                },
                valueRange = 0.85f..1.6f,
            )
            var gridLocal by remember(settings.gridColumns) {
                mutableFloatStateOf(settings.gridColumns.toFloat())
            }
            Text(
                stringResource(R.string.settings_grid_columns, gridLocal.toInt()),
                style = MaterialTheme.typography.bodyLarge,
            )
            NovaSlider(
                value = gridLocal,
                onValueChange = { v -> gridLocal = v },
                onValueChangeFinished = {
                    vm.updateSettings {
                        it.copy(gridColumns = gridLocal.toInt().coerceIn(2, 6))
                    }
                },
                valueRange = 2f..6f,
                steps = 3,
            )
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            ExtrasSectionHeader("Layout")
            Text(
                stringResource(R.string.settings_start_section),
                style = MaterialTheme.typography.bodyLarge,
            )
            FadeEdgeChipRow {
                StartSection.entries.forEach { section ->
                    NovaChip(label = section.name.lowercase()
                                    .replaceFirstChar { c -> c.uppercase() }, selected = settings.startSection == section, onClick = { vm.updateSettings { it.copy(startSection = section) } })
                }
            }
        }
                }
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("playback"))) {
            item(key = "playback") {
                SettingsGroupCard(
                    title = "Playback",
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
        // Playback, cleaned up (v1.2.161): picker rows with
        // the label inline, compact toggles, plain short
        // descriptions (frame rate / gestures / background
        // details trimmed to what they do).
        Column(
            modifier = Modifier,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PlaybackPickerRow("Live format") {
                NovaChip(label = "HLS", selected = settings.streamFormat == StreamFormat.HLS, onClick = { vm.updateSettings { it.copy(streamFormat = StreamFormat.HLS) } })
                NovaChip(label = "MPEG-TS", selected = settings.streamFormat == StreamFormat.TS, onClick = { vm.updateSettings { it.copy(streamFormat = StreamFormat.TS) } })
            }
            PlaybackPickerRow("Buffer") {
                BufferProfile.entries.forEach { profile ->
                    NovaChip(label = profile.name.lowercase()
                                    .replaceFirstChar { c -> c.uppercase() }, selected = settings.bufferProfile == profile, onClick = { vm.updateSettings { it.copy(bufferProfile = profile) } })
                }
            }
            Text(
                "Higher buffer = fewer stalls, slower start.",
                style = MaterialTheme.typography.bodySmall,
                color = NovaColors.TextTertiary,
            )
            Text(stringResource(R.string.user_agent), style = MaterialTheme.typography.bodyLarge)
            FadeEdgeChipRow {
                AppSettings.UA_PRESETS.forEach { preset ->
                    NovaChip(label = preset, selected = settings.userAgentPreset == preset, onClick = { vm.updateSettings { it.copy(userAgentPreset = preset) } })
                }
            }
            if (settings.userAgentPreset == "Custom") {
                OutlinedTextField(
                    value = customUa,
                    onValueChange = { customUa = it },
                    label = { Text(stringResource(R.string.custom_user_agent)) },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    colors = novaFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                GlassButton(
                    text = "Save user agent", small = true, compact = true,
                    onClick = {
                        vm.updateSettings { it.copy(userAgentCustom = customUa) }
                        NovaToast.makeText(context, "User agent saved", NovaToast.LENGTH_SHORT).show()
                    },
                )
            }
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            SettingsSwitch(
                title = "Auto picture-in-picture",
                subtitle = "Shrink to PiP when you leave the app",
                checked = settings.autoPip,
                onChecked = { v -> vm.updateSettings { it.copy(autoPip = v) } },
            )
            SettingsSwitch(
                title = "Keep screen on",
                subtitle = "No screen sleep while playing",
                checked = settings.keepScreenOn,
                onChecked = { v -> vm.updateSettings { it.copy(keepScreenOn = v) } },
            )
            SettingsSwitch(
                title = "Match frame rate",
                subtitle = "Display follows video fps (24fps film " +
                    "→ 120/72/48Hz), less judder",
                checked = settings.matchFrameRate,
                onChecked = { v -> vm.updateSettings { it.copy(matchFrameRate = v) } },
            )
            SettingsSwitch(
                title = "Extra player gestures",
                subtitle = "Long-press 2x • swipe to seek • pinch zoom",
                checked = settings.extraPlayerGestures,
                onChecked = { v -> vm.updateSettings { it.copy(extraPlayerGestures = v) } },
            )
            SettingsSwitch(
                title = "Background audio",
                subtitle = "Keep listening minimized / locked, " +
                    "with notification controls",
                checked = settings.backgroundAudio,
                onChecked = { v ->
                    if (v && android.os.Build.VERSION.SDK_INT >= 33) {
                        backgroundAudioPermission.launch(
                            android.Manifest.permission.POST_NOTIFICATIONS
                        )
                    }
                    vm.updateSettings { it.copy(backgroundAudio = v) }
                },
            )
        }
                }
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("sync"))) {
            item(key = "sync") {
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
            item(key = "catalog") {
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
        // Catalog, cleaned up (v1.2.161): frequency is a
        // stylish picker shape (not chips), status is one
        // pill line, refresh is primary, health is a flat
        // row with its result inline.
        Column(
            modifier = Modifier,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            var frequencyExpanded by remember { mutableStateOf(false) }
            val frequencyInteraction =
                remember { MutableInteractionSource() }
            val frequencyChevron by animateFloatAsState(
                targetValue = if (frequencyExpanded) 180f else 0f,
                animationSpec = spring(
                    dampingRatio = 0.72f, stiffness = 380f,
                ),
                label = "frequencyChevron",
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(NovaColors.InkCard)
                    .border(
                        1.dp,
                        NovaColors.Violet.copy(alpha = 0.30f),
                        RoundedCornerShape(22.dp),
                    ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pressBounce(frequencyInteraction, 0.985f)
                        .clickable(
                            interactionSource = frequencyInteraction,
                            indication = null,
                        ) { frequencyExpanded = !frequencyExpanded }
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Automatic refresh",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "On app open when due, never mid-session",
                            style = MaterialTheme.typography.bodySmall,
                            color = NovaColors.TextSecondary,
                        )
                    }
                    Text(
                        settings.autoRefresh,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = NovaColors.Cyan,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        Icons.Filled.KeyboardArrowDown,
                        contentDescription = "Change refresh frequency",
                        tint = NovaColors.TextSecondary,
                        modifier = Modifier
                            .size(24.dp)
                            .graphicsLayer {
                                rotationZ = frequencyChevron
                            },
                    )
                }
                AnimatedVisibility(
                    visible = frequencyExpanded,
                    enter = expandVertically(
                        animationSpec = spring(
                            dampingRatio = 0.86f, stiffness = 320f,
                        ),
                    ) + fadeIn(tween(200)),
                    exit = shrinkVertically(tween(180)) +
                        fadeOut(tween(120)),
                ) {
                    Column(
                        modifier = Modifier.padding(
                            start = 10.dp, end = 10.dp, bottom = 10.dp,
                        ),
                    ) {
                        AppSettings.AUTO_REFRESH_OPTIONS
                            .forEach { option ->
                                val selected =
                                    settings.autoRefresh == option
                                val optionInteraction = remember(option) {
                                    MutableInteractionSource()
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .then(
                                            if (selected) {
                                                Modifier.background(
                                                    NovaColors
                                                        .accentGradient,
                                                )
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .pressBounce(
                                            optionInteraction, 0.98f,
                                        )
                                        .clickable(
                                            interactionSource =
                                                optionInteraction,
                                            indication = null,
                                        ) {
                                            vm.updateSettings {
                                                it.copy(
                                                    autoRefresh = option,
                                                )
                                            }
                                            frequencyExpanded = false
                                        }
                                        .padding(
                                            horizontal = 14.dp,
                                            vertical = 11.dp,
                                        ),
                                    verticalAlignment =
                                        Alignment.CenterVertically,
                                ) {
                                    Text(
                                        option,
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme
                                            .typography.bodyLarge,
                                        fontWeight = if (selected) {
                                            FontWeight.Bold
                                        } else {
                                            FontWeight.Normal
                                        },
                                        color = if (selected) {
                                            Color.White
                                        } else {
                                            NovaColors.TextPrimary
                                        },
                                    )
                                    if (selected) {
                                        Icon(
                                            Icons.Filled.Check,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                    }
                }
            }
            val fetchedAt = state.catalog?.fetchedAt ?: 0L
            if (fetchedAt > 0) {
                val nextAuto = CatalogQuery.nextAutoRefreshAt(
                    settings.autoRefresh, fetchedAt,
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(NovaColors.InkCardSoft)
                        .border(
                            1.dp,
                            NovaColors.Violet.copy(alpha = 0.35f),
                            RoundedCornerShape(50),
                        )
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF34D399)),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Updated " +
                            formatCatalogTimestamp(fetchedAt) +
                            if (nextAuto != null) {
                                " · Next " +
                                    formatCatalogTimestamp(nextAuto)
                            } else {
                                " · Manual only"
                            },
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = NovaColors.TextSecondary,
                        maxLines = 1,
                    )
                }
            }
            GradientButton(
                text = "Refresh catalog now",
                onClick = { vm.refreshCatalog() },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "Live TV, then Movies, then Series",
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodySmall,
                color = NovaColors.TextTertiary,
                textAlign = TextAlign.Center,
            )
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Server health",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        healthResult
                            ?: "Ping server, check account",
                        style = MaterialTheme.typography.bodySmall,
                        color = NovaColors.TextSecondary,
                    )
                }
                GlassButton(
                    text = if (healthChecking) "Checking…" else "Check",
                    small = true,
                    compact = true,
                    onClick = {
                        if (!healthChecking) {
                            healthChecking = true
                            healthResult = "Checking…"
                            settingsScope.launch {
                                vm.serverHealth()
                                    .onSuccess { healthResult = it }
                                    .onFailure {
                                        healthResult = it.message
                                            ?: "Server unreachable"
                                    }
                                healthChecking = false
                            }
                        }
                    },
                )
            }
        }
                }
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("downloads"))) {
            item(key = "downloads") {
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
        // Downloads & storage, cleaned up (v1.2.161): storage
        // bar + compact folder row, conditional schedule
        // hours, fade-edge speed row, orphan cleanup only
        // when orphans exist. Short descriptions throughout.
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val summary = downloadSummary
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Storage",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(NovaColors.InkCardSoft)
                        .border(
                            1.dp, NovaColors.accentGradient,
                            RoundedCornerShape(50),
                        )
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (summary == null) {
                            "Measuring…"
                        } else {
                            DownloadStorage
                                .formatBytes(summary.totalBytes) +
                                " used"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = NovaColors.Cyan,
                    )
                }
            }
            if (summary != null && summary.freeBytes > 0) {
                val usedFraction = (
                    summary.totalBytes.toFloat() /
                        (summary.totalBytes + summary.freeBytes)
                            .coerceAtLeast(1L)
                    ).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(50))
                        .background(NovaColors.InkCardSoft),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(
                                usedFraction.coerceAtLeast(0.02f),
                            )
                            .height(8.dp)
                            .clip(RoundedCornerShape(50))
                            .background(NovaColors.accentGradient),
                    )
                }
            }
            Text(
                if (summary == null) {
                    "Measuring download storage…"
                } else {
                    summary.downloadCount.toString() +
                        if (summary.downloadCount == 1) {
                            " download"
                        } else {
                            " downloads"
                        } + if (summary.freeBytes >= 0) {
                            " · " + DownloadStorage
                                .formatBytes(summary.freeBytes) +
                                " free"
                        } else {
                            ""
                        }
                },
                style = MaterialTheme.typography.bodySmall,
                color = NovaColors.TextSecondary,
            )
            // Folder: one compact row, reset only when a
            // custom folder is actually chosen.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Folder",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        if (settings.downloadFolderUri.isBlank()) {
                            "App folder (private)"
                        } else {
                            settings.downloadFolderName
                                .ifBlank { "Chosen folder" }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = NovaColors.TextSecondary,
                        maxLines = 1,
                    )
                }
                GlassButton(
                    text = "Change",
                    small = true,
                    compact = true,
                    onClick = { downloadFolderLauncher.launch(null) },
                )
                if (settings.downloadFolderUri.isNotBlank()) {
                    GlassButton(
                        text = "App folder",
                        small = true,
                        compact = true,
                        onClick = {
                            vm.clearDownloadFolder()
                            NovaToast.makeText(
                                context,
                                "Downloads will use the app folder",
                                NovaToast.LENGTH_SHORT,
                            ).show()
                        },
                    )
                }
            }
            SettingsSwitch(
                title = "Wi-Fi-only downloads",
                subtitle = "Wait for Wi-Fi, pause if it drops",
                checked = settings.downloadWifiOnly,
                onChecked = { v ->
                    vm.updateSettings { it.copy(downloadWifiOnly = v) }
                },
            )
            SettingsSwitch(
                title = "Download schedule",
                subtitle = if (settings.downloadScheduleEnabled) {
                    "Window " + NetworkGate.hourLabel(
                        settings.downloadScheduleStartHour,
                    ) + "–" + NetworkGate.hourLabel(
                        settings.downloadScheduleEndHour,
                    ) + if (
                        settings.downloadScheduleStartHour ==
                        settings.downloadScheduleEndHour
                    ) {
                        " (all day)"
                    } else {
                        ""
                    }
                } else {
                    "Only run inside chosen hours"
                },
                checked = settings.downloadScheduleEnabled,
                onChecked = { v ->
                    vm.updateSettings {
                        it.copy(downloadScheduleEnabled = v)
                    }
                },
            )
            // Conditional: hour pickers only when schedule on.
            if (settings.downloadScheduleEnabled) {
                Text(
                    "Start hour",
                    style = MaterialTheme.typography.bodyLarge,
                )
                FadeEdgeChipRow {
                    (0..23).forEach { hour ->
                        NovaChip(
                            NetworkGate.hourLabel(hour),
                            settings.downloadScheduleStartHour == hour,
                        ) {
                            vm.updateSettings {
                                it.copy(
                                    downloadScheduleStartHour = hour,
                                )
                            }
                        }
                    }
                }
                Text(
                    "End hour",
                    style = MaterialTheme.typography.bodyLarge,
                )
                FadeEdgeChipRow {
                    (0..23).forEach { hour ->
                        NovaChip(
                            NetworkGate.hourLabel(hour),
                            settings.downloadScheduleEndHour == hour,
                        ) {
                            vm.updateSettings {
                                it.copy(
                                    downloadScheduleEndHour = hour,
                                )
                            }
                        }
                    }
                }
            }
            Text(
                "Speed limit",
                style = MaterialTheme.typography.bodyLarge,
            )
            FadeEdgeChipRow {
                AppSettings.DOWNLOAD_SPEED_OPTIONS_KBPS.forEach { kbps ->
                    NovaChip(
                        if (kbps == 0) {
                            "Unlimited"
                        } else if (kbps < 1024) {
                            "$kbps KB/s"
                        } else {
                            val mbps = kbps / 1024.0
                            if (mbps % 1.0 == 0.0) {
                                "${mbps.toInt()} MB/s"
                            } else {
                                "$mbps MB/s"
                            }
                        },
                        settings.downloadSpeedLimitKbps == kbps,
                    ) {
                        vm.updateSettings {
                            it.copy(downloadSpeedLimitKbps = kbps)
                        }
                    }
                }
            }
            // Conditional: orphan cleanup only when orphans
            // actually exist, as one compact row.
            if (summary != null && summary.orphanCount > 0) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        summary.orphanCount.toString() +
                            " orphaned file" +
                            if (summary.orphanCount == 1) {
                                ""
                            } else {
                                "s"
                            } + " · " + DownloadStorage
                                .formatBytes(summary.orphanBytes),
                        style = MaterialTheme.typography.bodySmall,
                        color = NovaColors.TextSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    GlassButton(
                        text = "Clean up",
                        small = true,
                        compact = true,
                        onClick = {
                            settingsScope.launch {
                                val freed = vm.cleanUpOrphans()
                                downloadSummary = runCatching {
                                    vm.downloadStorageSummary()
                                }.getOrNull()
                                NovaToast.makeText(
                                    context,
                                    "Freed " + DownloadStorage
                                        .formatBytes(freed),
                                    NovaToast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                    )
                }
            }
        }
                }
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("extras"))) {
            item(key = "extras") {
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
        // Player extras, cleaned up (v1.2.161): grouped
        // (Playback / Skip / Subtitles / Language / TV),
        // short one-line descriptions, skip fallback slider
        // only when it can actually apply, subtitle look in
        // one card, language chip rows with a fading edge.
        Column(
            modifier = Modifier,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExtrasSectionHeader("Playback")
            SettingsSwitch(
                title = "Auto-play next episode",
                subtitle = "Countdown at episode end, tap to cancel",
                checked = settings.autoNextEpisode,
                onChecked = { v -> vm.updateSettings { it.copy(autoNextEpisode = v) } },
            )
            SettingsSwitch(
                title = "Resume last live channel",
                subtitle = "Reopen it when the app starts",
                checked = settings.resumeLastLive,
                onChecked = { v -> vm.updateSettings { it.copy(resumeLastLive = v) } },
            )
            SettingsSwitch(
                title = "Playback stats overlay",
                subtitle = "Resolution, bitrate, codec, buffer",
                checked = settings.statsOverlay,
                onChecked = { v -> vm.updateSettings { it.copy(statsOverlay = v) } },
            )
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            ExtrasSectionHeader("Skip")
            SettingsSwitch(
                title = "Skip Intro & Next Episode",
                subtitle = "Exact timestamps only — no data, no button",
                checked = settings.skipSegmentsEnabled,
                onChecked = { v -> vm.updateSettings { it.copy(skipSegmentsEnabled = v) } },
            )
            // Conditional: the fixed-seconds fallback only
            // exists when exact segments are off (the player
            // shows it only then), so its slider does too.
            if (!settings.skipSegmentsEnabled) {
                var skipLocal by remember(settings.skipIntroSeconds) {
                    mutableFloatStateOf(
                        settings.skipIntroSeconds.toFloat(),
                    )
                }
                Text(
                    "Fallback skip: ${skipLocal.toInt()}s",
                    style = MaterialTheme.typography.bodyLarge,
                )
                NovaSlider(
                    value = skipLocal,
                    onValueChange = { v -> skipLocal = v },
                    onValueChangeFinished = {
                        vm.updateSettings {
                            it.copy(
                                skipIntroSeconds = skipLocal.toInt(),
                            )
                        }
                    },
                    valueRange = 10f..180f,
                )
            }
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            ExtrasSectionHeader("Subtitles")
            // Subtitle look in one card: live preview on top,
            // then size, color and the three style toggles.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(NovaColors.InkCard)
                    .border(
                        1.dp,
                        NovaColors.Violet.copy(alpha = 0.30f),
                        RoundedCornerShape(20.dp),
                    )
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                var subSizeLocal by remember(settings.subtitleSizeSp) {
                    mutableFloatStateOf(
                        settings.subtitleSizeSp.toFloat(),
                    )
                }
                SubtitleStylePreview(
                    sizeSp = subSizeLocal.toInt(),
                    colorName = settings.subtitleColor,
                    background = settings.subtitleBackground,
                    bold = settings.subtitleBold,
                    outline = settings.subtitleOutline,
                )
                Text(
                    "Size: ${subSizeLocal.toInt()}sp",
                    style = MaterialTheme.typography.bodyLarge,
                )
                NovaSlider(
                    value = subSizeLocal,
                    onValueChange = { v -> subSizeLocal = v },
                    onValueChangeFinished = {
                        vm.updateSettings {
                            it.copy(
                                subtitleSizeSp = subSizeLocal.toInt(),
                            )
                        }
                    },
                    valueRange = 12f..32f,
                )
                FadeEdgeChipRow {
                    AppSettings.SUBTITLE_COLORS.forEach { color ->
                        NovaChip(
                            color,
                            settings.subtitleColor == color,
                        ) {
                            vm.updateSettings {
                                it.copy(subtitleColor = color)
                            }
                        }
                    }
                }
                SettingsSwitch(
                    title = "Background",
                    subtitle = "Dark box behind text",
                    checked = settings.subtitleBackground,
                    onChecked = { v ->
                        vm.updateSettings {
                            it.copy(subtitleBackground = v)
                        }
                    },
                )
                SettingsSwitch(
                    title = "Bold",
                    subtitle = "Thicker text",
                    checked = settings.subtitleBold,
                    onChecked = { v ->
                        vm.updateSettings { it.copy(subtitleBold = v) }
                    },
                )
                SettingsSwitch(
                    title = "Outline",
                    subtitle = "Dark edge over bright scenes",
                    checked = settings.subtitleOutline,
                    onChecked = { v ->
                        vm.updateSettings {
                            it.copy(subtitleOutline = v)
                        }
                    },
                )
            }
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            ExtrasSectionHeader("Language")
            Text(
                "Preferred audio",
                style = MaterialTheme.typography.bodyLarge,
            )
            FadeEdgeChipRow {
                AppSettings.LANGUAGES.forEach { lang ->
                    NovaChip(
                        if (lang.isBlank()) "Auto"
                        else lang.uppercase(),
                        settings.preferredAudioLanguage == lang,
                    ) {
                        vm.updateSettings {
                            it.copy(preferredAudioLanguage = lang)
                        }
                    }
                }
            }
            Text(
                "Preferred subtitles",
                style = MaterialTheme.typography.bodyLarge,
            )
            FadeEdgeChipRow {
                AppSettings.LANGUAGES.forEach { lang ->
                    NovaChip(
                        if (lang.isBlank()) "Auto"
                        else lang.uppercase(),
                        settings.preferredSubtitleLanguage == lang,
                    ) {
                        vm.updateSettings {
                            it.copy(preferredSubtitleLanguage = lang)
                        }
                    }
                }
            }
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            ExtrasSectionHeader("TV")
            SettingsSwitch(
                title = "Arabic subtitles on Samsung TV",
                subtitle = "Send Arabic subtitles when casting (DLNA)",
                checked = settings.dlnaArabicSubtitles,
                onChecked = { v ->
                    vm.updateSettings {
                        it.copy(dlnaArabicSubtitles = v)
                    }
                },
            )
        }
                }
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("security"))) {
            item(key = "security") {
                SettingsGroupCard(
                    title = "Security & kids",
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
        Column(
            modifier = Modifier,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (settings.appLockEnabled) {
                Text(
                    "App lock is on (PIN + fingerprint/face when available).",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton(text = "Change PIN", small = true, compact = true, onClick = { showAppLockSetup = true })
                    GlassButton(text = "Turn off", small = true, compact = true, onClick = { showAppLockDisable = true })
                }
            } else {
                GlassButton(text = "Set app lock PIN", small = true, compact = true, onClick = { showAppLockSetup = true })
            }
            SettingsSwitch(
                title = "Kids mode",
                subtitle = if (settings.parentalEnabled) {
                    "Only favorites are shown; exit needs the parental PIN"
                } else {
                    "Set a parental PIN first (below), then enable kids mode"
                },
                checked = settings.kidsMode,
                onChecked = { v ->
                    if (!v || settings.parentalEnabled) {
                        vm.updateSettings { it.copy(kidsMode = v) }
                    } else {
                        NovaToast.makeText(
                            context,
                            "Set a parental PIN first",
                            NovaToast.LENGTH_SHORT,
                        ).show()
                    }
                },
            )
        }
            Text(stringResource(R.string.parental_control), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
        Column(
            modifier = Modifier,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (settings.parentalEnabled) {
                Text(
                    "Adult categories are hidden behind your PIN.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton(text = "Change PIN", small = true, compact = true, onClick = { showPinSetup = true })
                    GlassButton(text = "Turn off", small = true, compact = true, onClick = { showPinDisable = true })
                }
            } else {
                Text(
                    "Hide adult categories and channels behind a 4-digit PIN.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                GlassButton(text = "Set PIN and enable", small = true, compact = true, onClick = { showPinSetup = true })
            }
        }
                }
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("data"))) {
            item(key = "data") {
                SettingsGroupCard(
                    title = "Data & backup",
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
        // Data & backup, cleaned up (v1.2.161): cache total +
        // compact breakdown with two clear chips, library
        // clears as one compact row, backup as ONE row of
        // three actions, diagnostics as a quiet footer.
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val breakdown = cacheBreakdown
            val fmt = com.neo.novastream.data.CacheBudget::formatBytes
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Cache",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(NovaColors.InkCardSoft)
                        .border(
                            1.dp, NovaColors.accentGradient,
                            RoundedCornerShape(50),
                        )
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (breakdown == null) {
                            "Measuring…"
                        } else {
                            fmt(breakdown.totalBytes) + " total"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = NovaColors.Cyan,
                    )
                }
            }
            Text(
                if (breakdown == null) {
                    "Measuring cache…"
                } else {
                    "Catalog ${fmt(breakdown.catalogBytes)} · " +
                        "Posters ${fmt(breakdown.posterBytes)} · " +
                        "Trailers ${fmt(breakdown.trailerBytes)} · " +
                        "Playback ${fmt(breakdown.playbackBytes)} · " +
                        "Subtitles ${fmt(breakdown.subtitleBytes)}" +
                        if (breakdown.otherBytes > 0) {
                            " · Other ${fmt(breakdown.otherBytes)}"
                        } else {
                            ""
                        }
                },
                style = MaterialTheme.typography.bodySmall,
                color = NovaColors.TextSecondary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton(
                    text = "Clear catalog",
                    small = true,
                    compact = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        vm.clearCache()
                        cacheBreakdown =
                            breakdown?.copy(catalogBytes = 0L)
                        NovaToast.makeText(
                            context,
                            "Catalog cache cleared — reloading catalog",
                            NovaToast.LENGTH_SHORT,
                        ).show()
                    },
                )
                GlassButton(
                    text = if (cacheClearing) {
                        "Clearing…"
                    } else {
                        "Clear media"
                    },
                    small = true,
                    compact = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (!cacheClearing) {
                            cacheClearing = true
                            settingsScope.launch {
                                cacheBreakdown = runCatching {
                                    vm.clearMediaCaches()
                                }.getOrNull() ?: cacheBreakdown
                                cacheClearing = false
                                NovaToast.makeText(
                                    context,
                                    "Poster, trailer, playback & " +
                                        "subtitle cache cleared",
                                    NovaToast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                    },
                )
            }
            Text(
                "Downloads, settings and profiles are never " +
                    "touched by cache clears.",
                style = MaterialTheme.typography.bodySmall,
                color = NovaColors.TextTertiary,
            )
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            Text(
                "Library" + (state.activeViewer?.let {
                    " • ${it.name}"
                } ?: ""),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton(
                    text = "History (${progress.history.size})",
                    small = true,
                    compact = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        vm.clearHistory()
                        NovaToast.makeText(
                            context, "History cleared",
                            NovaToast.LENGTH_SHORT,
                        ).show()
                    },
                )
                GlassButton(
                    text = "Favorites (${state.favorites.size})",
                    small = true,
                    compact = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        vm.clearFavorites()
                        NovaToast.makeText(
                            context, "Favorites cleared",
                            NovaToast.LENGTH_SHORT,
                        ).show()
                    },
                )
                GlassButton(
                    text = "Continue (${progress.continueWatching.size})",
                    small = true,
                    compact = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        vm.clearContinue()
                        NovaToast.makeText(
                            context, "Cleared",
                            NovaToast.LENGTH_SHORT,
                        ).show()
                    },
                )
            }
            Text(
                "Tap to clear that list.",
                style = MaterialTheme.typography.bodySmall,
                color = NovaColors.TextTertiary,
            )
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            Text(
                "Backup",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            // Backup in ONE row: plain export (no passwords),
            // encrypted export (passwords, passphrase), import.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton(
                    text = "Export",
                    small = true,
                    compact = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        exportLauncher.launch("novastream-backup.json")
                    },
                )
                GlassButton(
                    text = "Encrypted",
                    small = true,
                    compact = true,
                    modifier = Modifier.weight(1f),
                    onClick = { showExportPassphrase = true },
                )
                GlassButton(
                    text = "Import",
                    small = true,
                    compact = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        importLauncher.launch(
                            arrayOf("application/json", "*/*"),
                        )
                    },
                )
            }
            Text(
                "Export excludes passwords • Encrypted includes " +
                    "them, locked with a passphrase • Import " +
                    "previews first.",
                style = MaterialTheme.typography.bodySmall,
                color = NovaColors.TextTertiary,
            )
            // Diagnostics: quiet footer, not a full row.
            val diagnosticsInteraction =
                remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .pressBounce(diagnosticsInteraction, 0.985f)
                    .clickable(
                        interactionSource = diagnosticsInteraction,
                        indication = null,
                    ) {
                        diagnosticsLauncher.launch(
                            "streamora-diagnostics.txt",
                        )
                    }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Export diagnostics for support",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = NovaColors.TextTertiary,
                    textAlign = TextAlign.Center,
                )
            }
        }
                }
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("about"))) {
            item(key = "about") {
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
        // About, cleaned up (v1.2.161): name + version pill on
        // one line, one short description, update as the
        // primary action, licenses as a flat row -- no card
        // nested inside the group card.
        Column(
            modifier = Modifier,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Streamora",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                )
                val versionName = remember {
                    runCatching {
                        context.packageManager
                            .getPackageInfo(context.packageName, 0)
                            .versionName
                    }.getOrNull() ?: ""
                }
                if (versionName.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(NovaColors.InkCardSoft)
                            .border(
                                1.dp, NovaColors.accentGradient,
                                RoundedCornerShape(50),
                            )
                            .padding(
                                horizontal = 12.dp, vertical = 5.dp,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "v$versionName",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = NovaColors.Cyan,
                        )
                    }
                }
            }
            Text(
                "IPTV player for your own Xtream / M3U " +
                    "subscription. No content included.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            UpdateSettingsRow(vm = vm)
            val licensesInteraction =
                remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .pressBounce(licensesInteraction, 0.985f)
                    .clickable(
                        interactionSource = licensesInteraction,
                        indication = null,
                    ) { showLicenses = true }
                    .padding(horizontal = 4.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Open-source licenses",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "FFmpeg audio decoder (LGPL)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme
                            .onSurfaceVariant,
                    )
                }
                Icon(
                    Icons.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
                }
            }
        }

        if (settingsQuery.isNotBlank() && !settingsAnyVisible(settingsQuery, state.activeProfile?.name ?: "")) {
            item(key = "none") {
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

    if (showLicenses) {
        val clipboard = LocalClipboardManager.current
        val ffmpegSourceUrl =
            "https://repo1.maven.org/maven2/io/put/" +
                "media3-ffmpeg-decoder/1.11.1+2/" +
                "media3-ffmpeg-decoder-1.11.1+2-" +
                "ffmpeg-source.tar.xz"
        NovaDialog(
            onDismissRequest = { showLicenses = false },
            icon = Icons.Filled.Description,
            title = "Open-source licenses",
            subtitle = "FFmpeg • LGPL-2.1-or-later",
            buttons = {
                GlassButton(
                    text = "Copy source link",
                    onClick = {
                        clipboard.setText(AnnotatedString(ffmpegSourceUrl))
                        NovaToast.makeText(
                            context, "FFmpeg source link copied",
                            NovaToast.LENGTH_SHORT,
                        ).show()
                    },
                    modifier = Modifier.weight(1f), compact = true,
                )
                GradientButton(
                    text = "Done",
                    fitText = true,
                    modifier = Modifier.weight(1f),
                    onClick = { showLicenses = false },
                )
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 430.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    licensesText.ifBlank { "Loading notices…" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    // ---- Batch D backup dialogs ----
    if (showExportPassphrase) {
        var passphrase by remember { mutableStateOf("") }
        var confirmPassphrase by remember { mutableStateOf("") }
        NovaDialog(
            onDismissRequest = { showExportPassphrase = false },
            icon = Icons.Filled.Folder,
            title = "Encrypted backup",
            subtitle = "Data & backup",
            buttons = {
                GlassButton(
                    text = "Cancel",
                    onClick = { showExportPassphrase = false },
                    modifier = Modifier.weight(1f), compact = true,
                )
                GradientButton(
                    text = "Export",
                    fitText = true,
                    enabled = passphrase.length >= 8 &&
                        passphrase == confirmPassphrase,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        pendingExportPassphrase = passphrase
                        showExportPassphrase = false
                        exportEncryptedLauncher.launch(
                            "streamora-backup-encrypted.json",
                        )
                    },
                )
            },
        ) {
            NovaDialogText(
                "The backup is locked with this passphrase and " +
                    "includes profile passwords. Without the " +
                    "passphrase it cannot be restored — there is " +
                    "no recovery.",
            )
            OutlinedTextField(
                value = passphrase,
                onValueChange = { passphrase = it },
                label = { Text("Passphrase (8+ characters)") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                shape = RoundedCornerShape(18.dp),
                colors = novaFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = confirmPassphrase,
                onValueChange = { confirmPassphrase = it },
                label = { Text(stringResource(R.string.repeat_passphrase)) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                shape = RoundedCornerShape(18.dp),
                colors = novaFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            if (confirmPassphrase.isNotEmpty() &&
                passphrase != confirmPassphrase
            ) {
                NovaDialogText("Passphrases do not match yet.")
            }
        }
    }
    pendingImportText?.let { importText ->
        var passphrase by remember(importText) { mutableStateOf("") }
        var unlocking by remember(importText) { mutableStateOf(false) }
        NovaDialog(
            onDismissRequest = { pendingImportText = null },
            icon = Icons.Filled.Folder,
            title = "Encrypted backup",
            subtitle = "Import backup",
            buttons = {
                GlassButton(
                    text = "Cancel",
                    onClick = { pendingImportText = null },
                    modifier = Modifier.weight(1f), compact = true,
                )
                GradientButton(
                    text = if (unlocking) "Unlocking…" else "Unlock",
                    fitText = true,
                    enabled = passphrase.isNotEmpty() && !unlocking,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        unlocking = true
                        settingsScope.launch {
                            vm.previewBackup(importText, passphrase)
                                .onSuccess { preview ->
                                    pendingImportText = null
                                    backupPreview = preview
                                }
                                .onFailure {
                                    unlocking = false
                                    NovaToast.makeText(
                                        context, it.message,
                                        NovaToast.LENGTH_LONG,
                                    ).show()
                                }
                        }
                    },
                )
            },
        ) {
            NovaDialogText(
                "This backup is encrypted. Enter its passphrase " +
                    "to preview what it contains — nothing is " +
                    "imported yet.",
            )
            OutlinedTextField(
                value = passphrase,
                onValueChange = { passphrase = it },
                label = { Text(stringResource(R.string.passphrase)) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                shape = RoundedCornerShape(18.dp),
                colors = novaFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    backupPreview?.let { preview ->
        var importing by remember(preview) { mutableStateOf(false) }
        NovaDialog(
            onDismissRequest = { backupPreview = null },
            icon = Icons.Filled.Download,
            title = "Import this backup?",
            subtitle = if (preview.encrypted) {
                "Encrypted backup preview"
            } else {
                "Backup preview"
            },
            buttons = {
                GlassButton(
                    text = "Cancel",
                    onClick = { backupPreview = null },
                    modifier = Modifier.weight(1f), compact = true,
                )
                GradientButton(
                    text = if (importing) "Importing…" else "Import",
                    fitText = true,
                    enabled = !importing,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        importing = true
                        settingsScope.launch {
                            vm.importBackup(preview)
                                .onSuccess { added ->
                                    backupPreview = null
                                    NovaToast.makeText(
                                        context,
                                        if (added > 0) {
                                            "Backup imported " +
                                                "($added profile(s) added)"
                                        } else {
                                            "Backup imported"
                                        } + if (
                                            preview.backup
                                                .includesPasswords
                                        ) {
                                            ". Passwords restored."
                                        } else {
                                            ". Re-enter profile " +
                                                "passwords to use them."
                                        },
                                        NovaToast.LENGTH_LONG,
                                    ).show()
                                }
                                .onFailure {
                                    importing = false
                                    NovaToast.makeText(
                                        context, it.message,
                                        NovaToast.LENGTH_LONG,
                                    ).show()
                                }
                        }
                    },
                )
            },
        ) {
            if (preview.profileNames.isNotEmpty()) {
                NovaDialogText(
                    "Profiles: " +
                        preview.profileNames.joinToString(", "),
                )
            }
            preview.counts.forEach { (label, count) ->
                NovaDialogText("$label: $count")
            }
            if (preview.backup.exportedAtMs > 0) {
                NovaDialogText(
                    "Exported " + java.text.SimpleDateFormat(
                        "dd MMM yyyy HH:mm", java.util.Locale.US,
                    ).format(
                        java.util.Date(preview.backup.exportedAtMs),
                    ) + if (preview.backup.appVersion.isNotBlank()) {
                        " · Streamora " + preview.backup.appVersion
                    } else {
                        ""
                    },
                )
            }
            preview.warnings.forEach { warning ->
                NovaDialogText("• $warning")
            }
        }
    }
    if (showViewers) {
        ViewerSwitcherDialog(
            vm = vm,
            state = state,
            onDismiss = { showViewers = false },
            onServerProfiles = {
                showViewers = false
                onProfiles()
            },
        )
    }
    if (showPinSetup) {
        PinDialog(
            title = "Set parental PIN",
            onDismiss = { showPinSetup = false },
            onSubmit = { pin ->
                vm.setParentalPin(pin)
                showPinSetup = false
                NovaToast.makeText(context, "Parental control on", NovaToast.LENGTH_SHORT).show()
                true
            },
            confirmNewPin = true,
        )
    }
    if (showAppLockSetup) {
        PinDialog(
            title = "Set app lock PIN",
            onDismiss = { showAppLockSetup = false },
            onSubmit = { pin ->
                vm.setAppLockPin(pin)
                showAppLockSetup = false
                NovaToast.makeText(context, "App lock on", NovaToast.LENGTH_SHORT).show()
                true
            },
            confirmNewPin = true,
        )
    }
    if (showAppLockDisable) {
        PinDialog(
            title = "Enter app PIN to turn off",
            onDismiss = { showAppLockDisable = false },
            onSubmit = { pin ->
                val ok = vm.tryAppLock(pin)
                if (ok) {
                    vm.disableAppLock()
                    showAppLockDisable = false
                }
                ok
            },
            lockMessage = { vm.appLockPinLockMessage() },
        )
    }
    if (showPinDisable) {
        PinDialog(
            title = "Enter PIN to turn off",
            onDismiss = { showPinDisable = false },
            onSubmit = { pin ->
                val ok = vm.tryUnlockAdult(pin)
                if (ok) {
                    vm.disableParental()
                    showPinDisable = false
                }
                ok
            },
            lockMessage = { vm.parentalPinLockMessage() },
        )
    }
}


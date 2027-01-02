package com.neo.novastream.ui

import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.neo.novastream.data.Diagnostics
import com.neo.novastream.data.TraceCapture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SettingsDataGroup(
    vm: AppViewModel, slice: SettingsSlice, refs: SettingsRefs,
) {
    // Leaf collect (v1.2.217): progress ticks recompose only
    // this group, never whole Settings while scrolling.
    val progress by vm.progressState.collectAsStateWithLifecycle()
    // Data & backup, cleaned up (v1.2.161): cache total +
    // compact breakdown with two clear chips, library
    // clears as one compact row, backup as ONE row of
    // three actions, diagnostics as a quiet footer.
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val breakdown = refs.cacheBreakdown
        val fmt = com.neo.novastream.data.CacheBudget::formatBytes
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                L10n.t("Cache"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .border(
                        1.dp, NovaColors.accentGradient,
                        RoundedCornerShape(50),
                    )
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    L10n.t(
                        if (breakdown == null) {
                            "Measuring…"
                        } else {
                            fmt(breakdown.totalBytes) + " total"
                        },
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (LocalNovaDark.current) NovaColors.Cyan else Color(0xFF0E7490),
                )
            }
        }
        Text(
            L10n.t(if (breakdown == null) {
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
            }),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassButton(
                text = "Clear catalog",
                small = true,
                compact = true,
                modifier = Modifier.weight(1f),
                onClick = {
                    vm.clearCache()
                    refs.cacheBreakdown =
                        breakdown?.copy(catalogBytes = 0L)
                    NovaToast.makeText(
                        refs.context,
                        "Catalog cache cleared — reloading catalog",
                        NovaToast.LENGTH_SHORT,
                    ).show()
                },
            )
            GlassButton(
                text = if (refs.cacheClearing) {
                    "Clearing…"
                } else {
                    "Clear media"
                },
                small = true,
                compact = true,
                modifier = Modifier.weight(1f),
                onClick = {
                    if (!refs.cacheClearing) {
                        refs.cacheClearing = true
                        refs.settingsScope.launch {
                            refs.cacheBreakdown = runCatching {
                                vm.clearMediaCaches()
                            }.getOrNull() ?: refs.cacheBreakdown
                            refs.cacheClearing = false
                            NovaToast.makeText(
                                refs.context,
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
            L10n.t(
                "Downloads, settings and profiles are never " +
                    "touched by cache clears.",
            ),
            style = MaterialTheme.typography.bodySmall,
            color = if (LocalNovaDark.current) NovaColors.TextTertiary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider(
            color = NovaColors.Violet.copy(alpha = 0.22f),
        )
        Text(
            L10n.t("Library") + (slice.activeViewer?.let {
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
                        refs.context, "History cleared",
                        NovaToast.LENGTH_SHORT,
                    ).show()
                },
            )
            GlassButton(
                text = "Favorites (${slice.favoritesCount})",
                small = true,
                compact = true,
                modifier = Modifier.weight(1f),
                onClick = {
                    vm.clearFavorites()
                    NovaToast.makeText(
                        refs.context, "Favorites cleared",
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
                        refs.context, "Cleared",
                        NovaToast.LENGTH_SHORT,
                    ).show()
                },
            )
        }
        Text(
            L10n.t("Tap to clear that list."),
            style = MaterialTheme.typography.bodySmall,
            color = if (LocalNovaDark.current) NovaColors.TextTertiary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider(
            color = NovaColors.Violet.copy(alpha = 0.22f),
        )
        Text(
            L10n.t("Backup"),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        // Backup in ONE row: plain export (no passwords),
        // encrypted export (passwords, passphrase), import.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassButton(
                text = L10n.t("Export"),
                small = true,
                compact = true,
                modifier = Modifier.weight(1f),
                onClick = {
                    refs.exportLauncher.launch("novastream-backup.json")
                },
            )
            GlassButton(
                text = "Encrypted",
                small = true,
                compact = true,
                modifier = Modifier.weight(1f),
                onClick = { refs.showExportPassphrase = true },
            )
            GlassButton(
                text = L10n.t("Import"),
                small = true,
                compact = true,
                modifier = Modifier.weight(1f),
                onClick = {
                    refs.importLauncher.launch(
                        arrayOf("application/json", "*/*"),
                    )
                },
            )
        }
        Text(
            L10n.t(
                "Export excludes passwords • Encrypted includes " +
                    "them, locked with a passphrase • Import " +
                    "previews first.",
            ),
            style = MaterialTheme.typography.bodySmall,
            color = if (LocalNovaDark.current) NovaColors.TextTertiary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider(
            color = NovaColors.Violet.copy(alpha = 0.22f),
        )
        // Diagnostics (v1.2.226): opt-in only, local and
        // redacted. Turning it off clears what was kept
        // (AppViewModel.updateSettings -> Diagnostics.clear).
        var diagnosticsReport by remember {
            mutableStateOf<DiagnosticsReportPreview?>(null)
        }
        var diagnosticsCreating by remember {
            mutableStateOf(false)
        }
        var crashReport by remember {
            mutableStateOf(Diagnostics.pendingCrashReport())
        }
        var showCrashReport by remember { mutableStateOf(false) }
        SettingsSwitch(
            title = L10n.t("Opt-in diagnostics"),
            subtitle = L10n.t("No credentials or URLs"),
            checked = slice.settings.diagnosticsEnabled,
            onChecked = { v ->
                if (!v) diagnosticsReport = null
                vm.updateSettings {
                    it.copy(diagnosticsEnabled = v)
                }
            },
        )
        // Approved preview (2026-12-28): local-only pill,
        // report card, then a check-before-sharing sheet.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(50))
                .background(Color(0xFF063B35).copy(alpha = 0.55f))
                .border(
                    1.dp, Color(0xFF2DD4BF).copy(alpha = 0.75f),
                    RoundedCornerShape(50),
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                L10n.t(
                    "● Local only · No telemetry · " +
                        "Nothing sent automatically",
                ),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = if (LocalNovaDark.current) {
                    Color(0xFF5EEAD4)
                } else {
                    Color(0xFF0F766E)
                },
                textAlign = TextAlign.Center,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(
                    MaterialTheme.colorScheme.surfaceContainerHigh,
                )
                .border(
                    1.dp,
                    NovaColors.Violet.copy(alpha = 0.35f),
                    RoundedCornerShape(20.dp),
                )
                .padding(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        L10n.t("Diagnostics report"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        L10n.t("You check it before sharing"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme
                            .onSurfaceVariant,
                    )
                }
                GradientButton(
                    text = if (diagnosticsCreating) {
                        "Creating…"
                    } else {
                        "Create report"
                    },
                    compact = true,
                    fitText = true,
                    minHeight = 44.dp,
                    enabled = !diagnosticsCreating,
                    onClick = {
                        diagnosticsCreating = true
                        refs.settingsScope.launch {
                            diagnosticsReport = withContext(
                                Dispatchers.Default,
                            ) {
                                vm.diagnosticsReportPreview()
                            }
                            diagnosticsCreating = false
                        }
                    },
                )
            }
        }
        // Exact-action trace (Mohammed 2027-01-02): start
        // here, go do the one stuttering action, stop from
        // the floating pill, share only by tap. Local and
        // fixed-field redacted; never auto-sent.
        val traceState by TraceCapture.state
            .collectAsStateWithLifecycle()
        val traceClipboard = LocalClipboardManager.current
        fun shareTrace(text: String) {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(
                    Intent.EXTRA_SUBJECT,
                    "Streamora trace capture",
                )
                putExtra(Intent.EXTRA_TEXT, text)
            }
            runCatching {
                refs.context.startActivity(
                    Intent.createChooser(
                        intent, L10n.t("Share trace…"),
                    ),
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(
                    MaterialTheme.colorScheme.surfaceContainerHigh,
                )
                .border(
                    1.dp,
                    NovaColors.Violet.copy(alpha = 0.35f),
                    RoundedCornerShape(20.dp),
                )
                .padding(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    L10n.t("Stutter trace capture"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    L10n.t("Start, do the exact stuttering action, then tap Stop on the red pill. Local only, no titles or URLs."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme
                        .onSurfaceVariant,
                )
                if (traceState.active) {
                    Row(
                        horizontalArrangement =
                            Arrangement.spacedBy(8.dp),
                    ) {
                        GradientButton(
                            text = L10n.t("Stop & share trace"),
                            compact = true,
                            fitText = true,
                            minHeight = 44.dp,
                            modifier = Modifier.weight(1.4f),
                            onClick = {
                                TraceCapture.stop()
                                    ?.let { shareTrace(it) }
                            },
                        )
                        GlassButton(
                            text = L10n.t("Stop"),
                            small = true,
                            compact = true,
                            modifier = Modifier.weight(1f),
                            onClick = { TraceCapture.stop() },
                        )
                    }
                } else {
                    Row(
                        horizontalArrangement =
                            Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(10L, 20L, 30L).forEach { seconds ->
                            GlassButton(
                                text = "${seconds}s",
                                small = true,
                                compact = true,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    TraceCapture.start(
                                        seconds * 1_000L,
                                    )
                                    NovaToast.makeText(
                                        refs.context,
                                        "Trace started: do the " +
                                            "stuttering action now",
                                        NovaToast.LENGTH_LONG,
                                    ).show()
                                },
                            )
                        }
                    }
                }
                if (traceState.hasReport && !traceState.active) {
                    Text(
                        L10n.t("Last trace ready") +
                            ": ${traceState.reportFrames} frames, " +
                            "worst ${traceState.reportWorstMs}ms",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme
                            .onSurfaceVariant,
                    )
                    Row(
                        horizontalArrangement =
                            Arrangement.spacedBy(8.dp),
                    ) {
                        GradientButton(
                            text = L10n.t("Share trace…"),
                            compact = true,
                            fitText = true,
                            minHeight = 44.dp,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                TraceCapture.lastReport()
                                    ?.let { shareTrace(it) }
                            },
                        )
                        GlassButton(
                            text = L10n.t("Copy trace"),
                            small = true,
                            compact = true,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                TraceCapture.lastReport()?.let {
                                    traceClipboard.setText(
                                        AnnotatedString(it),
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }
        crashReport?.let {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                    )
                    .border(
                        1.dp,
                        NovaColors.Violet.copy(alpha = 0.35f),
                        RoundedCornerShape(20.dp),
                    )
                    .padding(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            L10n.t("Crash report saved"),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        Text(
                            L10n.t(
                                "Saved on this phone only. " +
                                    "Nothing was sent automatically.",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                        )
                    }
                    GradientButton(
                        text = "View report",
                        compact = true,
                        fitText = true,
                        minHeight = 44.dp,
                        onClick = { showCrashReport = true },
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassButton(
                text = L10n.t("Clear"),
                small = true,
                compact = true,
                modifier = Modifier.weight(1f),
                onClick = {
                    Diagnostics.clear()
                    diagnosticsReport = null
                    NovaToast.makeText(
                        refs.context, "Diagnostics cleared",
                        NovaToast.LENGTH_SHORT,
                    ).show()
                },
            )
            GlassButton(
                text = L10n.t("Export"),
                small = true,
                compact = true,
                modifier = Modifier.weight(1f),
                onClick = {
                    refs.diagnosticsLauncher.launch(
                        "streamora-diagnostics.txt",
                    )
                },
            )
        }
        diagnosticsReport?.let { report ->
            DiagnosticsReportSheet(
                report = report,
                onDismiss = { diagnosticsReport = null },
            )
        }
        if (showCrashReport) {
            crashReport?.let { report ->
                CrashReportSheet(
                    report = report,
                    onDismiss = { showCrashReport = false },
                    onDeleted = {
                        crashReport = null
                        showCrashReport = false
                    },
                )
            }
        }
    }
}

/** Approved report-preview sheet: Mohammed sees the exact
 *  sections first; Share/Copy are his tap only, Not now
 *  leaves everything on the phone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DiagnosticsReportSheet(
    report: DiagnosticsReportPreview,
    onDismiss: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val clipboard = LocalClipboardManager.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
        ),
        shape = RoundedCornerShape(
            topStart = 28.dp, topEnd = 28.dp,
        ),
        containerColor = MaterialTheme.colorScheme
            .surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 2.dp)
                    .size(width = 44.dp, height = 5.dp)
                    .clip(RoundedCornerShape(50))
                    .background(NovaColors.accentGradient),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 760.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                L10n.t("Report preview"),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                L10n.t("Check everything before you share it"),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            DiagnosticsReportSection(
                icon = Icons.Filled.BarChart,
                title = "Jank frames",
            ) {
                if (!report.collectionEnabled) {
                    Text(
                        L10n.t(
                            "Diagnostics collection is off. " +
                                "Turn it on, scroll Home or " +
                                "Series, then create again.",
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme
                            .onSurfaceVariant,
                    )
                } else if (report.frameTotal == 0) {
                    Text(
                        L10n.t(
                            "No frame samples yet. Scroll " +
                                "Home or Series, then create " +
                                "the report again.",
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme
                            .onSurfaceVariant,
                    )
                } else {
                    val percent = report.frameJanky * 100.0 /
                        report.frameTotal
                    Text(
                        L10n.t(
                            "${L10n.number(report.frameTotal.toLong())} " +
                                "frames · " +
                                "${L10n.number(report.frameJanky.toLong())} " +
                                "janky (" +
                                String.format(
                                    java.util.Locale.US,
                                    "%.1f", percent,
                                ) + "%)",
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme
                            .onSurfaceVariant,
                    )
                    Text(
                        L10n.t(
                            "p95 frame " +
                                "${L10n.number(report.frameP95Ms)} ms",
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme
                            .onSurfaceVariant,
                    )
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement =
                            Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(top = 6.dp),
                    ) {
                        report.recentFrameMs.forEach { ms ->
                            Box(
                                modifier = Modifier
                                    .width(18.dp)
                                    .height(
                                        (8 + ms.coerceAtMost(40) / 2)
                                            .toInt().dp,
                                    )
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(
                                        if (ms > 16L) {
                                            Color(0xFFFF2E7E)
                                        } else {
                                            Color(0xFF2DD4BF)
                                        },
                                    ),
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Text(
                            L10n.t("pink = slow"),
                            style = MaterialTheme.typography
                                .bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                        )
                    }
                }
            }
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            DiagnosticsReportSection(
                icon = Icons.Filled.Refresh,
                title = "Updater state",
            ) {
                report.updaterLines.forEach { line ->
                    Text(
                        L10n.t(line),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme
                            .onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            DiagnosticsReportSection(
                icon = Icons.Filled.Tv,
                title = "Cast log (redacted)",
            ) {
                if (report.castLines.isEmpty()) {
                    Text(
                        L10n.t("No cast relay events recorded."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme
                            .onSurfaceVariant,
                    )
                } else {
                    report.castLines.forEach { line ->
                        Text(
                            line,
                            style = MaterialTheme.typography
                                .bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        Color(0xFF063B35).copy(alpha = 0.55f),
                    )
                    .border(
                        1.dp,
                        Color(0xFF2DD4BF).copy(alpha = 0.75f),
                        RoundedCornerShape(16.dp),
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    L10n.t(
                        "Not included: passwords · " +
                            "server address · history",
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (LocalNovaDark.current) {
                        Color(0xFF5EEAD4)
                    } else {
                        Color(0xFF0F766E)
                    },
                    textAlign = TextAlign.Center,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                GradientButton(
                    text = "Share report…",
                    modifier = Modifier.weight(1f),
                    onClick = {                        val intent = Intent(Intent.ACTION_SEND)
                            .apply {
                                type = "text/plain"
                                putExtra(
                                    Intent.EXTRA_SUBJECT,
                                    "Streamora diagnostics report",
                                )
                                putExtra(
                                    Intent.EXTRA_TEXT, report.text,
                                )
                            }
                        runCatching {
                            context.startActivity(
                                Intent.createChooser(
                                    intent,
                                    L10n.t("Share report…"),
                                ),
                            )
                        }
                    },
                )
                GlassButton(
                    text = "Copy report",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        clipboard.setText(
                            AnnotatedString(report.text),
                        )
                        NovaToast.makeText(
                            context, "Report copied",
                            NovaToast.LENGTH_SHORT,
                        ).show()
                    },
                )
            }
            GlassButton(
                text = "Not now",
                modifier = Modifier.fillMaxWidth(),
                onClick = onDismiss,
            )
            Text(
                L10n.t(
                    "Not now — you choose if/when it " +
                        "leaves your phone",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
            )
        }
    }
}

@Composable
private fun DiagnosticsReportSection(
    icon: ImageVector,
    title: String,
    content: @Composable () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFFFF2E7E)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                L10n.t(title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
            )
            content()
        }
    }
}

/** Next successful open: show the saved crash report first.
 *  Share/Copy/Not now/Delete are Mohammed's tap only; any
 *  action marks it seen so the sheet never repeats on later
 *  opens, while the report stays in Settings Diagnostics. */
@Composable
internal fun PendingCrashReportHost() {
    var report by remember {
        mutableStateOf(Diagnostics.unseenCrashReport())
    }
    report?.let { text ->
        CrashReportSheet(
            report = text,
            onDismiss = { report = null },
            onDeleted = { report = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CrashReportSheet(
    report: String,
    onDismiss: () -> Unit,
    onDeleted: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val clipboard = LocalClipboardManager.current
    ModalBottomSheet(
        onDismissRequest = {
            Diagnostics.markCrashReportSeen()
            onDismiss()
        },
        sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
        ),
        shape = RoundedCornerShape(
            topStart = 28.dp, topEnd = 28.dp,
        ),
        containerColor = MaterialTheme.colorScheme
            .surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 2.dp)
                    .size(width = 44.dp, height = 5.dp)
                    .clip(RoundedCornerShape(50))
                    .background(NovaColors.accentGradient),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 760.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                L10n.t("Streamora crashed last time"),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                L10n.t(
                    "The crash reason was saved on this phone " +
                        "only, with private details removed. " +
                        "Nothing was sent automatically.",
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        MaterialTheme.colorScheme
                            .surfaceContainerHigh,
                    )
                    .border(
                        1.dp,
                        NovaColors.Violet.copy(alpha = 0.35f),
                        RoundedCornerShape(16.dp),
                    )
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
            ) {
                Text(
                    report,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme
                        .onSurfaceVariant,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        Color(0xFF063B35).copy(alpha = 0.55f),
                    )
                    .border(
                        1.dp,
                        Color(0xFF2DD4BF).copy(alpha = 0.75f),
                        RoundedCornerShape(16.dp),
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    L10n.t(
                        "Not included: password · username · " +
                            "server address · watched titles · " +
                            "history · pairing codes",
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (LocalNovaDark.current) {
                        Color(0xFF5EEAD4)
                    } else {
                        Color(0xFF0F766E)
                    },
                    textAlign = TextAlign.Center,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                GradientButton(
                    text = "Share report…",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        Diagnostics.markCrashReportSeen()
                        val intent = Intent(Intent.ACTION_SEND)
                            .apply {
                                type = "text/plain"
                                putExtra(
                                    Intent.EXTRA_SUBJECT,
                                    "Streamora crash report",
                                )
                                putExtra(
                                    Intent.EXTRA_TEXT, report,
                                )
                            }
                        runCatching {
                            context.startActivity(
                                Intent.createChooser(
                                    intent,
                                    L10n.t("Share report…"),
                                ),
                            )
                        }
                    },
                )
                GlassButton(
                    text = "Copy report",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        Diagnostics.markCrashReportSeen()
                        clipboard.setText(AnnotatedString(report))
                        NovaToast.makeText(
                            context, "Report copied",
                            NovaToast.LENGTH_SHORT,
                        ).show()
                    },
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                GlassButton(
                    text = "Not now",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        Diagnostics.markCrashReportSeen()
                        onDismiss()
                    },
                )
                GlassButton(
                    text = "Delete report",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        Diagnostics.deleteCrashReport()
                        onDeleted()
                    },
                )
            }
            Text(
                L10n.t(
                    "Not now keeps it in Settings, under " +
                        "Diagnostics report.",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
            )
        }
    }
}

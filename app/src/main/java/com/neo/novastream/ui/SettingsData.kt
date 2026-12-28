package com.neo.novastream.ui

import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.neo.novastream.data.Diagnostics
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
        var diagnosticsPreview by remember {
            mutableStateOf<String?>(null)
        }
        SettingsSwitch(
            title = L10n.t("Opt-in diagnostics"),
            subtitle = L10n.t("No credentials or URLs"),
            checked = slice.settings.diagnosticsEnabled,
            onChecked = { v ->
                if (!v) diagnosticsPreview = null
                vm.updateSettings {
                    it.copy(diagnosticsEnabled = v)
                }
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassButton(
                text = L10n.t("Preview"),
                small = true,
                compact = true,
                modifier = Modifier.weight(1f),
                onClick = {
                    if (diagnosticsPreview != null) {
                        diagnosticsPreview = null
                    } else {
                        refs.settingsScope.launch {
                            diagnosticsPreview = withContext(
                                Dispatchers.Default,
                            ) {
                                vm.diagnosticsExport()
                            }
                        }
                    }
                },
            )
            GlassButton(
                text = L10n.t("Clear"),
                small = true,
                compact = true,
                modifier = Modifier.weight(1f),
                onClick = {
                    Diagnostics.clear()
                    diagnosticsPreview = null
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
        Text(
            L10n.t("Export diagnostics for support"),
            style = MaterialTheme.typography.bodySmall,
            color = if (LocalNovaDark.current) NovaColors.TextTertiary else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        diagnosticsPreview?.let { preview ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .border(
                        1.dp,
                        NovaColors.Violet.copy(alpha = 0.35f),
                        RoundedCornerShape(14.dp),
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text(
                    if (preview.length > 1600) {
                        preview.take(1600) + "\n\u2026"
                    } else {
                        preview
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 14,
                    overflow = androidx.compose.ui.text.style
                        .TextOverflow.Ellipsis,
                )
            }
        }
    }
}

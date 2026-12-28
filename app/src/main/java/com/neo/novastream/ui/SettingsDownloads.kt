package com.neo.novastream.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.DownloadStorage
import com.neo.novastream.data.NetworkGate
import kotlinx.coroutines.launch

@Composable
internal fun SettingsDownloadsGroup(vm: AppViewModel, settings: AppSettings, refs: SettingsRefs) {
    // Downloads & storage, cleaned up (v1.2.161): storage
    // bar + compact folder row, conditional schedule
    // hours, fade-edge speed row, orphan cleanup only
    // when orphans exist. Short descriptions throughout.
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val summary = refs.downloadSummary
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                L10n.t("Storage"),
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
                        if (summary == null) {
                            "Measuring…"
                        } else {
                            DownloadStorage
                                .formatBytes(summary.totalBytes) +
                                " used"
                        },
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (LocalNovaDark.current) NovaColors.Cyan else Color(0xFF0E7490),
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
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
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
            L10n.t(if (summary == null) {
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
            }),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Folder: one compact row, reset only when a
        // custom folder is actually chosen.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    L10n.t("Folder"),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    L10n.t(
                        if (settings.downloadFolderUri.isBlank()) {
                            "App folder (private)"
                        } else {
                            settings.downloadFolderName
                                .ifBlank { "Chosen folder" }
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
            GlassButton(
                text = "Change",
                small = true,
                compact = true,
                onClick = { refs.downloadFolderLauncher.launch(null) },
            )
            if (settings.downloadFolderUri.isNotBlank()) {
                GlassButton(
                    text = L10n.t("App folder"),
                    small = true,
                    compact = true,
                    onClick = {
                        vm.clearDownloadFolder()
                        NovaToast.makeText(
                            refs.context,
                            "Downloads will use the app folder",
                            NovaToast.LENGTH_SHORT,
                        ).show()
                    },
                )
            }
        }
        SettingsSwitch(
            title = L10n.t("Wi-Fi-only downloads"),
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
                L10n.t("Start hour"),
                style = MaterialTheme.typography.bodyLarge,
            )
            FadeEdgeChipRow {
                for (hour in 0..23) {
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
                L10n.t("End hour"),
                style = MaterialTheme.typography.bodyLarge,
            )
            FadeEdgeChipRow {
                for (hour in 0..23) {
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
            L10n.t("Speed limit"),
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
        // Subtitle bundled with each download (v1.2.226):
        // "" = none, "ar" is the default so Arabic subtitles
        // travel with the file for offline playback.
        Text(
            L10n.t("Download subtitles"),
            style = MaterialTheme.typography.bodyLarge,
        )
        FadeEdgeChipRow {
            AppSettings.LANGUAGES.forEach { lang ->
                NovaChip(
                    when (lang) {
                        "" -> L10n.t("Off")
                        "ar" -> L10n.t("Arabic")
                        else -> lang.uppercase()
                    },
                    settings.downloadSubtitleLanguage == lang,
                    description = L10n.languageName(lang),
                ) {
                    vm.updateSettings {
                        it.copy(downloadSubtitleLanguage = lang)
                    }
                }
            }
        }
        // Soft storage cap (v1.2.226): new downloads stop
        // starting once downloads reach the limit; nothing
        // already downloaded is deleted by the cap itself.
        Text(
            L10n.t("Storage limit"),
            style = MaterialTheme.typography.bodyLarge,
        )
        FadeEdgeChipRow {
            listOf(0, 512, 1024, 2048, 5120, 10240, 20480)
                .forEach { limitMb ->
                    NovaChip(
                        when {
                            limitMb == 0 -> L10n.t("Unlimited")
                            limitMb < 1024 -> "$limitMb MB"
                            else -> "${limitMb / 1024} GB"
                        },
                        settings.downloadStorageLimitMb == limitMb,
                    ) {
                        vm.updateSettings {
                            it.copy(
                                downloadStorageLimitMb = limitMb,
                            )
                        }
                    }
                }
        }
        if (settings.downloadStorageLimitMb > 0 &&
            summary != null
        ) {
            Text(
                DownloadStorage.formatBytes(summary.totalBytes) +
                    " / " + if (
                        settings.downloadStorageLimitMb < 1024
                    ) {
                        "${settings.downloadStorageLimitMb} MB"
                    } else {
                        "${settings.downloadStorageLimitMb / 1024} GB"
                    },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SettingsSwitch(
            title = L10n.t("Auto-delete watched downloads"),
            subtitle = L10n.t(
                "Delete a download after you finish watching it",
            ),
            checked = settings.autoDeleteWatchedDownloads,
            onChecked = { v ->
                vm.updateSettings {
                    it.copy(autoDeleteWatchedDownloads = v)
                }
            },
        )
        // Conditional: orphan cleanup only when orphans
        // actually exist, as one compact row.
        if (summary != null && summary.orphanCount > 0) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    L10n.t(summary.orphanCount.toString() +
                        " orphaned file" +
                        if (summary.orphanCount == 1) {
                            ""
                        } else {
                            "s"
                        } + " · " + DownloadStorage
                            .formatBytes(summary.orphanBytes)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                GlassButton(
                    text = L10n.t("Clean up"),
                    small = true,
                    compact = true,
                    onClick = {
                        refs.settingsScope.launch {
                            val freed = vm.cleanUpOrphans()
                            refs.downloadSummary = runCatching {
                                vm.downloadStorageSummary()
                            }.getOrNull()
                            NovaToast.makeText(
                                refs.context,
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

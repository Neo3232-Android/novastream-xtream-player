package com.neo.novastream.ui

import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.Episode

@Composable
internal fun SettingsExtrasGroup(vm: AppViewModel, settings: AppSettings) {
    // Player extras, cleaned up (v1.2.161): grouped
    // (Playback / Skip / Subtitles / Language / TV),
    // short one-line descriptions, skip fallback slider
    // only when it can actually apply, subtitle look in
    // one card, language chip rows with a fading edge.
    Column(
        modifier = Modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ExtrasSectionHeader(L10n.t("Playback"))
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
        ExtrasSectionHeader(L10n.t("Skip"))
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
                L10n.t("Fallback skip: ${skipLocal.toInt()}s"),
                style = MaterialTheme.typography.bodyLarge,
            )
            NovaSlider(
                value = skipLocal,
                description = "Skip Intro",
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
        ExtrasSectionHeader(L10n.t("Subtitles"))
        // Subtitle look in one card: live preview on top,
        // then size, color and the three style toggles.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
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
                L10n.t("Size: ${subSizeLocal.toInt()}sp"),
                style = MaterialTheme.typography.bodyLarge,
            )
            NovaSlider(
                value = subSizeLocal,
                description = "Size",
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
                title = L10n.t("Background"),
                subtitle = "Dark box behind text",
                checked = settings.subtitleBackground,
                onChecked = { v ->
                    vm.updateSettings {
                        it.copy(subtitleBackground = v)
                    }
                },
            )
            SettingsSwitch(
                title = L10n.t("Bold"),
                subtitle = "Thicker text",
                checked = settings.subtitleBold,
                onChecked = { v ->
                    vm.updateSettings { it.copy(subtitleBold = v) }
                },
            )
            SettingsSwitch(
                title = L10n.t("Outline"),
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
        ExtrasSectionHeader(L10n.t("Language"))
        Text(
            L10n.t("Preferred audio"),
            style = MaterialTheme.typography.bodyLarge,
        )
        FadeEdgeChipRow {
            AppSettings.LANGUAGES.forEach { lang ->
                NovaChip(
                    if (lang.isBlank()) "Auto"
                    else lang.uppercase(),
                    settings.preferredAudioLanguage == lang,
                    description = L10n.languageName(lang),
                ) {
                    vm.updateSettings {
                        it.copy(preferredAudioLanguage = lang)
                    }
                }
            }
        }
        Text(
            L10n.t("Preferred subtitles"),
            style = MaterialTheme.typography.bodyLarge,
        )
        FadeEdgeChipRow {
            AppSettings.LANGUAGES.forEach { lang ->
                NovaChip(
                    if (lang.isBlank()) "Auto (Arabic)"
                    else lang.uppercase(),
                    settings.preferredSubtitleLanguage == lang,
                    description = L10n.languageName(lang),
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
        ExtrasSectionHeader(L10n.t("TV"))
        SettingsSwitch(
            title = L10n.t("Arabic subtitles on Samsung TV"),
            subtitle = L10n.t("Send Arabic subtitles when casting (DLNA)"),
            checked = settings.dlnaArabicSubtitles,
            onChecked = { v ->
                vm.updateSettings {
                    it.copy(dlnaArabicSubtitles = v)
                }
            },
        )
    }
}

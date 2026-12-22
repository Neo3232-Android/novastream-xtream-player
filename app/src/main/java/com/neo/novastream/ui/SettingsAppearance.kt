package com.neo.novastream.ui

import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.neo.novastream.ui.R
import androidx.compose.ui.res.stringResource
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.StartSection
import com.neo.novastream.data.MediumLater
import com.neo.novastream.data.ThemeMode
import kotlinx.coroutines.delay

@Composable
internal fun SettingsAppearanceGroup(vm: AppViewModel, settings: AppSettings, refs: SettingsRefs) {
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
                            val localeManager = refs.context.getSystemService(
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
                hzInfo = (refs.context as? android.app.Activity)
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

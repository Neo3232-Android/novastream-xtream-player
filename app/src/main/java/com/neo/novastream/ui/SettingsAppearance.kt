package com.neo.novastream.ui

import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.neo.novastream.data.FeaturedCardStyle
import com.neo.novastream.data.TitleCardStyle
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
        ExtrasSectionHeader(L10n.t("Design"))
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
        Text(
            L10n.t("Featured card style"),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
        )
        Text(
            L10n.t("Pick how Featured titles look on Home."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FeaturedCardStyle.entries.forEach { style ->
            FeaturedStyleRow(
                style = style,
                selected = settings.featuredCardStyle == style,
            ) {
                vm.updateSettings { it.copy(featuredCardStyle = style) }
            }
        }
        Text(
            L10n.t(
                "Applies to Home Featured only. " +
                    "Animation v2 bounce stays the same.",
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            L10n.t("Title card style"),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
        )
        Text(
            L10n.t("Pick how title cards look everywhere."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TitleCardStyle.entries.forEach { style ->
            TitleCardStyleRow(
                style = style,
                selected = settings.titleCardStyle == style,
            ) {
                vm.updateSettings {
                    it.copy(titleCardStyle = style)
                }
            }
        }
        HorizontalDivider(
            color = NovaColors.Violet.copy(alpha = 0.22f),
        )
        ExtrasSectionHeader(L10n.t("Motion & access"))
        SettingsSwitch(
            title = stringResource(R.string.settings_bouncy_animations),
            subtitle = if (settings.dataSaver) stringResource(R.string.settings_bouncy_paused_data_saver) else "",
            checked = settings.bouncyAnimations,
            onChecked = { v -> vm.updateSettings { it.copy(bouncyAnimations = v) } },
        )
        SettingsSwitch(
            title = L10n.t("Reduce motion"),
            subtitle = "Calmer animation everywhere",
            checked = settings.reduceMotion,
            onChecked = { v -> vm.updateSettings { it.copy(reduceMotion = v) } },
        )
        SettingsSwitch(
            title = L10n.t("High contrast"),
            subtitle = "Stronger text and borders",
            checked = settings.highContrast,
            onChecked = { v -> vm.updateSettings { it.copy(highContrast = v) } },
        )
        HorizontalDivider(
            color = NovaColors.Violet.copy(alpha = 0.22f),
        )
        ExtrasSectionHeader(L10n.t("Language"))
        Text(stringResource(R.string.app_language), style = MaterialTheme.typography.bodyLarge)
        Text(
            L10n.t("Arabic includes full RTL layout, Arabic search and Arabic subtitle defaults."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FadeEdgeChipRow {
            MediumLater.APP_LANGUAGES.forEach { (code, label) ->
                NovaChip(label, settings.appLanguage == code) {
                    vm.updateSettings { it.copy(appLanguage = code) }
                    LocaleSupport.apply(code)
                }
            }
        }
        HorizontalDivider(
            color = NovaColors.Violet.copy(alpha = 0.22f),
        )
        ExtrasSectionHeader(L10n.t("Colors"))
        Text(
            L10n.t(
                "Nebula Silk: glowy aurora artwork. Aurora: " +
                    "glass, moving lights. Classic: previous look.",
            ),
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
        // All seven swatches fit the card width (Deep Ocean
        // Glow first/default): size derives from available
        // width, capped at 52dp, never clipped.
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
                    L10n.t(
                        if (accent == "deepocean") {
                            "Deep Ocean Glow"
                        } else {
                            accent.replaceFirstChar {
                                c -> c.uppercase()
                            }
                        },
                    ),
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
                                NovaColors.accentStops(accent)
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
            L10n.t(if (hzInfo.first > 0f) {
                String.format(java.util.Locale.US,
                    "Now running at %.0fHz · panel max %.0fHz at this resolution",
                    hzInfo.first, hzInfo.second) +
                    if (hzInfo.first < hzInfo.second - 1f &&
                        settings.refreshRate == "Auto"
                    ) " (device may cap it in display settings)" else ""
            } else {
                "Auto uses your panel's highest rate (120/90Hz if available)."
            }),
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
            description = "Font size",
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
            description = "Grid columns",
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
        ExtrasSectionHeader(L10n.t("Layout"))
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


@Composable
private fun TitleCardStyleRow(
    style: TitleCardStyle,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val art = style == TitleCardStyle.ART_COLOUR
    val accent = style == TitleCardStyle.ACCENT
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(
                if (selected) {
                    NovaColors.Violet.copy(alpha = 0.16f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                        .copy(alpha = 0.35f)
                },
            )
            .border(
                if (selected) 1.6.dp else 1.dp,
                if (selected) {
                    NovaColors.Magenta
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                },
                RoundedCornerShape(24.dp),
            )
            .selectable(selected = selected, role = Role.RadioButton) {
                onClick()
            }
            .padding(horizontal = 11.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Mini card: Accent follows selected accent tokens,
        // Art shows poster panel, Classic dark panel. No glow.
        Column(
            modifier = Modifier
                .width(64.dp)
                .height(74.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    when {
                        accent ->
                            NovaColors.accentCardPanelBrush
                        art -> Brush.verticalGradient(
                            listOf(
                                Color(0xFF7F1D1D),
                                Color(0xFF450A0A),
                            ),
                        )
                        else -> Brush.verticalGradient(
                            listOf(
                                Color(0xFF11162B),
                                Color(0xFF11162B),
                            ),
                        )
                    },
                )
                .then(
                    if (accent) {
                        Modifier.border(
                            1.5.dp,
                            NovaColors
                                .accentCardOutlineBrush,
                            RoundedCornerShape(12.dp),
                        )
                    } else {
                        Modifier.border(
                            if (art) 2.dp else 1.dp,
                            if (art) {
                                Color(0xFFF87171)
                            } else {
                                NovaColors.Cyan
                            },
                            RoundedCornerShape(12.dp),
                        )
                    },
                ),
        ) {
            Box(
                Modifier.fillMaxWidth().height(38.dp)
                    .background(Color(0xFF991B1B)),
            )
            Column(Modifier.padding(7.dp)) {
                Box(
                    Modifier.width(40.dp).height(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(
                            when {
                                accent -> NovaColors
                                    .accentCardColors.title
                                art -> Color(0xFFFECDD3)
                                else -> Color.White
                            },
                        ),
                )
                SpacerHeight(5.dp)
                Box(
                    Modifier.width(24.dp).height(9.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFFF5C518)),
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                L10n.t(
                    when (style) {
                        TitleCardStyle.ACCENT ->
                            "Accent Cards"
                        TitleCardStyle.ART_COLOUR ->
                            "Art Colour Cards"
                        TitleCardStyle.CLASSIC ->
                            "Classic Cards"
                    },
                ),
                style = MaterialTheme.typography.titleMedium,
                fontWeight =
                    androidx.compose.ui.text.font.FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
            FeaturedStyleSubtitle(
                L10n.t(
                    when (style) {
                        TitleCardStyle.ACCENT ->
                            "Calm panels that follow your accent, no glow"
                        TitleCardStyle.ART_COLOUR ->
                            "Poster colours on every title card, no glow"
                        TitleCardStyle.CLASSIC ->
                            "Dark panels, accent outline"
                    },
                ),
            )
            if (accent) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(NovaColors.Magenta)
                        .padding(
                            horizontal = 10.dp, vertical = 3.dp,
                        ),
                ) {
                    Text(
                        L10n.t("Default").uppercase(),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight =
                            androidx.compose.ui.text.font
                                .FontWeight.ExtraBold,
                    )
                }
            }
        }
        RadioButton(
            selected = selected,
            onClick = onClick,
            modifier = Modifier.size(44.dp),
        )
    }
}

@Composable
private fun FeaturedStyleRow(
    style: FeaturedCardStyle,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val classic = style == FeaturedCardStyle.CLASSIC
    val title = L10n.t(if (classic) "Classic" else "Tilted")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(
                if (selected) NovaColors.Violet.copy(alpha = 0.16f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
            )
            .border(
                if (selected) 1.6.dp else 1.dp,
                if (selected) NovaColors.Magenta
                else MaterialTheme.colorScheme.outlineVariant,
                RoundedCornerShape(24.dp),
            )
            .selectable(selected = selected, role = Role.RadioButton) {
                onClick()
            }
            .padding(horizontal = 11.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Mini preview: Classic full-width, Tilted ghost
        // sides; both sampled art colour (Mohammed
        // 2026-12-28 Classic info/words/buttons like Tilted).
        Box(
            modifier = Modifier
                .width(100.dp)
                .height(74.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF11162B)),
        ) {
            if (!classic) {
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .width(16.dp).height(54.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF7F1D2D)),
                )
                Box(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .width(16.dp).height(54.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF14532D)),
                )
            }
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .width(if (classic) 92.dp else 68.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF7F1D1D))
                    .border(
                        1.2.dp,
                        Brush.linearGradient(
                            listOf(
                                Color(0xFFFCA5A5),
                                Color(0xFFDC2626),
                                Color(0xFFFCA5A5),
                            ),
                        ),
                        RoundedCornerShape(12.dp),
                    ),
            ) {
                Box(
                    Modifier.fillMaxWidth().height(31.dp).background(
                        Brush.linearGradient(
                            listOf(
                                Color(0xFFDC2626),
                                Color(0xFF450A0A),
                            ),
                        ),
                    ),
                )
                // No seam line in mini preview either
                // (Mohammed removed it 2026-12-29).
                Column(Modifier.padding(7.dp)) {
                    Box(
                        Modifier.width(46.dp).height(6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xFFFECDD3)),
                    )
                    SpacerHeight(5.dp)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        repeat(3) {
                            Box(
                                Modifier.width(20.dp).height(10.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        if (it == 0) {
                                            Color(0xFFDC2626)
                                        } else {
                                            Color(0xFF450A0A)
                                        },
                                    ),
                            )
                        }
                    }
                }
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
            FeaturedStyleSubtitle(
                L10n.t(if (classic) "Cinematic card" else "Immersive angled card"),
            )
            if (classic) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(NovaColors.Magenta)
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                ) {
                    Text(
                        L10n.t("Default").uppercase(),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
                    )
                }
            }
        }
        RadioButton(
            selected = selected,
            onClick = onClick,
            modifier = Modifier.size(44.dp),
        )
    }
}


@Composable
private fun FeaturedStyleSubtitle(text: String) {
    // Balanced approved layout: the mini stays a reasonable
    // 100dp; only this subtitle shrink-to-fits, so English,
    // Arabic and 160% text remain one full line.
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier = Modifier.fillMaxWidth(),
    ) {
        val base = MaterialTheme.typography.bodyMedium
        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
        val density = androidx.compose.ui.platform.LocalDensity.current
        var measureTick by remember(text) { mutableStateOf(0) }
        LaunchedEffect(text) {
            delay(400)
            measureTick++
            delay(1600)
            measureTick++
        }
        val measured = remember(text, base, density, measureTick) {
            measurer.measure(
                text,
                base,
                maxLines = 1,
                softWrap = false,
            ).size.width
        }
        val available = with(density) { maxWidth.toPx() } * 0.98f
        val fit = headerTextFit(measured, available, minScale = 0.42f)
        Text(
            text,
            style = base.copy(fontSize = base.fontSize * fit),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun SpacerHeight(height: androidx.compose.ui.unit.Dp) {
    Box(Modifier.height(height))
}

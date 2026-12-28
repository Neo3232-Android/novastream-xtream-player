package com.neo.novastream.ui

import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.neo.novastream.ui.R
import androidx.compose.ui.res.stringResource
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.BufferProfile
import com.neo.novastream.data.StreamFormat
import kotlinx.coroutines.launch

@Composable
internal fun SettingsPlaybackGroup(vm: AppViewModel, settings: AppSettings, refs: SettingsRefs) {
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
            L10n.t("Higher buffer = fewer stalls, slower start."),
            style = MaterialTheme.typography.bodySmall,
            color = if (LocalNovaDark.current) NovaColors.TextTertiary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(stringResource(R.string.user_agent), style = MaterialTheme.typography.bodyLarge)
        FadeEdgeChipRow {
            AppSettings.UA_PRESETS.forEach { preset ->
                NovaChip(label = preset, selected = settings.userAgentPreset == preset, onClick = { vm.updateSettings { it.copy(userAgentPreset = preset) } })
            }
        }
        if (settings.userAgentPreset == "Custom") {
            OutlinedTextField(
                value = refs.customUa,
                onValueChange = { refs.customUa = it },
                label = { Text(stringResource(R.string.custom_user_agent)) },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                colors = novaFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            GlassButton(
                text = "Save user agent", small = true, compact = true,
                onClick = {
                    vm.updateSettings { it.copy(userAgentCustom = refs.customUa) }
                    NovaToast.makeText(refs.context, "User agent saved", NovaToast.LENGTH_SHORT).show()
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
            title = L10n.t("Background audio"),
            subtitle = "Keep listening minimized / locked, " +
                "with notification controls",
            checked = settings.backgroundAudio,
            onChecked = { v ->
                if (v && android.os.Build.VERSION.SDK_INT >= 33) {
                    refs.backgroundAudioPermission.launch(
                        android.Manifest.permission.POST_NOTIFICATIONS
                    )
                }
                vm.updateSettings { it.copy(backgroundAudio = v) }
            },
        )
    }
}

package com.neo.novastream.player

import com.neo.novastream.ui.L10n

import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Slider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import com.neo.novastream.ui.R
import androidx.compose.ui.res.stringResource
import com.neo.novastream.data.MediumLater
import com.neo.novastream.ui.NovaChip
import com.neo.novastream.ui.NovaColors
import kotlinx.coroutines.delay

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PlayerSpeedDialog(refs: PlayerRefs) {
    if (refs.showSpeedDialog) {
        PlayerSheet(
            onDismissRequest = { refs.showSpeedDialog = false },
            title = { Text(stringResource(R.string.player_playback_speed)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(
                        listOf(0.5f, 0.75f, 1f),
                        listOf(1.25f, 1.5f, 2f),
                    ).forEach { row ->
                        Row(
                            horizontalArrangement =
                                Arrangement.spacedBy(8.dp),
                        ) {
                            row.forEach { s ->
                                NovaChip(
                                    label = if (s == 1f) {
                                        "Normal"
                                    } else {
                                        "${s}x"
                                    },
                                    selected = s == refs.speed,
                                    modifier = Modifier.weight(1f),
                                    fillWidth = true,
                                ) {
                                    refs.speed = s
                                    refs.saveSession { it.copy(speed = s) }
                                    refs.player.setPlaybackSpeed(s)
                                    refs.showSpeedDialog = false
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { refs.showSpeedDialog = false }) { Text(stringResource(R.string.action_close)) }
            },
        )
    }
}

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PlayerInfoDialog(refs: PlayerRefs) {
    if (refs.showInfoDialog) {
        val vf = refs.player.videoFormat
        val af = refs.player.audioFormat
        PlayerSheet(
            onDismissRequest = { refs.showInfoDialog = false },
            title = { Text(stringResource(R.string.stream_info)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SheetInfoRow("Title", refs.request.title)
                    SheetInfoRow(
                        "State",
                        when {
                            refs.errorText != null -> "Error"
                            refs.localStoppedForHandoff -> "Stopped"
                            refs.isBuffering -> "Buffering"
                            refs.isPlaying -> "Playing"
                            else -> "Paused"
                        },
                    )
                    SheetInfoRow(
                        "Format",
                        PlaybackStats.formatLabel(
                            refs.activePlaybackUrl, refs.request.ext,
                        ) + " · " + PlaybackStats.serverLabel(
                            refs.activePlaybackUrl, refs.request.url,
                        ),
                    )
                    if (vf != null) {
                        SheetInfoRow(
                            "Video",
                            "${vf.width}×${vf.height}" +
                                (if (vf.frameRate > 0) {
                                    " @ ${vf.frameRate} fps"
                                } else {
                                    ""
                                }),
                        )
                        PlaybackRecovery.friendlyCodec(
                            vf.codecs ?: vf.sampleMimeType
                        ).takeIf { it.isNotBlank() }?.let {
                            SheetInfoRow("Video codec", it)
                        }
                        if (vf.bitrate > 0) {
                            SheetInfoRow(
                                "Video bitrate",
                                PlaybackStats.formatKbps(vf.bitrate / 1000),
                            )
                        }
                    } else {
                        SheetInfoRow("Video", "Not available yet")
                    }
                    if (af != null) {
                        SheetInfoRow(
                            "Audio",
                            listOf(
                                PlaybackRecovery.friendlyCodec(
                                    af.codecs ?: af.sampleMimeType
                                ),
                                PlaybackRecovery.channelLayout(
                                    af.channelCount
                                ),
                                if (af.sampleRate > 0) {
                                    "${af.sampleRate} Hz"
                                } else {
                                    ""
                                },
                            ).filter { it.isNotBlank() }
                                .joinToString(" · "),
                        )
                        if (af.bitrate > 0) {
                            SheetInfoRow(
                                "Audio bitrate",
                                PlaybackStats.formatKbps(af.bitrate / 1000),
                            )
                        }
                    }
                    SheetInfoRow(
                        "Buffer ahead",
                        PlaybackStats.formatSeconds(
                            (refs.bufferedMs - refs.positionMs).coerceAtLeast(0L)
                        ) + " (${refs.player.bufferedPercentage}%)",
                    )
                    if (refs.bandwidthKbps > 0) {
                        SheetInfoRow(
                            "Network (est.)",
                            "~" + PlaybackStats.formatKbps(refs.bandwidthKbps),
                        )
                    }
                    if (refs.droppedFramesTotal > 0) {
                        SheetInfoRow(
                            "Dropped frames", "${refs.droppedFramesTotal}",
                        )
                    }
                    if (refs.recoveryAttempt > 0) {
                        SheetInfoRow(
                            "Auto-recovery",
                            "${refs.recoveryAttempt} attempt(s) this incident",
                        )
                    }
                    SheetInfoRow("Speed", "${refs.speed}x")
                }
            },
            confirmButton = {
                TextButton(onClick = { refs.showInfoDialog = false }) { Text(stringResource(R.string.action_close)) }
            },
        )
    }
}

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PlayerAudioDelayDialog(refs: PlayerRefs) {
    if (refs.showAudioDelayDialog) {
        PlayerSheet(
            onDismissRequest = { refs.showAudioDelayDialog = false },
            title = { Text(L10n.t("Audio delay / lip-sync")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(NovaColors.InkCardSoft)
                            .border(
                                1.dp, NovaColors.glassBorderSoft,
                                RoundedCornerShape(18.dp),
                            )
                            .padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            AudioDelayProcessor.label(refs.audioDelayMs),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = NovaColors.TextPrimary,
                        )
                    }
                    Text(
                        "Positive = audio later, negative = audio earlier. " +
                            "Saved for this title. Applies to decoded audio; " +
                            "HDMI passthrough bypasses it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NovaColors.TextSecondary,
                    )
                    Slider(
                        value = refs.audioDelayMs.toFloat(),
                        onValueChange = {
                            refs.audioDelayMs = AudioDelayProcessor.clamp(
                                (it / 50f).toLong() * 50L
                            )
                        },
                        valueRange = -2000f..2000f,
                        steps = 79,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NovaChip(
                            label = "-50 ms", selected = false,
                            modifier = Modifier.weight(1f),
                            fillWidth = true,
                        ) {
                            refs.audioDelayMs = AudioDelayProcessor.clamp(
                                refs.audioDelayMs - 50L
                            )
                        }
                        NovaChip(
                            label = L10n.t("Reset"),
                            selected = refs.audioDelayMs == 0L,
                            modifier = Modifier.weight(1f),
                            fillWidth = true,
                        ) { refs.audioDelayMs = 0L }
                        NovaChip(
                            label = "+50 ms", selected = false,
                            modifier = Modifier.weight(1f),
                            fillWidth = true,
                        ) {
                            refs.audioDelayMs = AudioDelayProcessor.clamp(
                                refs.audioDelayMs + 50L
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    refs.audioDelayProcessor.delayMs = refs.audioDelayMs
                    refs.delayPrefs.edit().putLong(refs.delayKey, refs.audioDelayMs).apply()
                    if ((refs.audioDelayMs != 0L) != refs.useDelayProcessor) {
                        // Crossing zero rebuilds the player with/without
                        // the processor, resuming at this position.
                        refs.rebuildResumeMs = runCatching {
                            refs.player.currentPosition
                        }.getOrDefault(0L).coerceAtLeast(0L)
                        refs.useDelayProcessor = refs.audioDelayMs != 0L
                    } else {
                        // Flush so the processor re-applies its
                        // silence/drop immediately — live included
                        // (structural phase: live delay used to
                        // wait for the next zap/seek). Live seeks
                        // to the live edge; VOD to its own spot.
                        if (refs.isLive) {
                            refs.player.seekToDefaultPosition()
                        } else {
                            refs.player.seekTo(refs.player.currentPosition)
                        }
                    }
                    refs.gestureHint = "Audio delay " +
                        AudioDelayProcessor.label(refs.audioDelayMs)
                    refs.showAudioDelayDialog = false
                }) { Text(stringResource(R.string.apply)) }
            },
        )
    }
}

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PlayerKeypadDialog(refs: PlayerRefs) {
    if (refs.showKeypad) {
        var entered by remember { mutableStateOf("") }
        PlayerSheet(
            onDismissRequest = { refs.showKeypad = false },
            title = { Text(stringResource(R.string.channel_number)) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        entered.ifBlank { "—" },
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        "1 – ${refs.request.liveSiblings.size}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(12.dp))
                    listOf(
                        listOf("1", "2", "3"),
                        listOf("4", "5", "6"),
                        listOf("7", "8", "9"),
                        listOf("⌫", "0", "Go"),
                    ).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { key ->
                                Box(
                                    modifier = Modifier
                                        .size(width = 76.dp, height = 56.dp)
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(
                                            if (key == "Go") {
                                                NovaColors.accentGradient
                                            } else {
                                                androidx.compose.ui.graphics
                                                    .Brush.verticalGradient(
                                                        listOf(
                                                            NovaColors
                                                                .InkHighest,
                                                            NovaColors
                                                                .InkCardSoft,
                                                        ),
                                                    )
                                            },
                                        )
                                        .border(
                                            1.dp,
                                            NovaColors.glassBorderSoft,
                                            RoundedCornerShape(18.dp),
                                        )
                                        .clickable {
                                        when (key) {
                                            "⌫" -> entered = entered.dropLast(1)
                                            "Go" -> {
                                                entered.toIntOrNull()?.let { number ->
                                                    if (number in 1..refs.request.liveSiblings.size) {
                                                        refs.showKeypad = false
                                                        refs.navZapIndex(number)
                                                    }
                                                }
                                            }
                                            else -> if (entered.length < 6) entered += key
                                        }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        key,
                                        style = MaterialTheme.typography
                                            .titleLarge,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = NovaColors.TextPrimary,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { refs.showKeypad = false }) { Text(L10n.t("Cancel")) }
            },
        )
    }
}

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PlayerQualityDialog(refs: PlayerRefs) {
    if (refs.showQualityDialog) {
        val videoGroups = refs.tracks?.groups?.filter {
            it.type == C.TRACK_TYPE_VIDEO
        } ?: emptyList()
        PlayerSheet(
            onDismissRequest = { refs.showQualityDialog = false },
            title = { Text(stringResource(R.string.quality)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SheetOption(
                        label = L10n.t("Auto"),
                        subtitle = "Best quality the stream offers",
                        icon = Icons.Filled.Info,
                    ) {
                        refs.player.trackSelectionParameters =
                            refs.player.trackSelectionParameters.buildUpon()
                                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                                .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
                                .build()
                        refs.gestureHint = "Quality: Auto"
                        refs.showQualityDialog = false
                    }
                    if (videoGroups.isEmpty() ||
                        videoGroups.all { it.length <= 1 }
                    ) {
                        Text(
                            "This stream has a single quality " +
                                "rendition, so there is nothing " +
                                "to switch between.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = NovaColors.TextSecondary,
                        )
                    }
                    videoGroups.forEach { group ->
                        for (i in 0 until group.length) {
                            val format = group.getTrackFormat(i)
                            SheetOption(
                                label = MediumLater.qualityLabel(
                                    format.width, format.height,
                                    format.bitrate, format.frameRate,
                                ),
                                subtitle = format.codecs.orEmpty(),
                                selected = group.isTrackSelected(i),
                                icon = Icons.Filled.Info,
                            ) {
                                refs.player.trackSelectionParameters =
                                    refs.player.trackSelectionParameters
                                        .buildUpon()
                                        .setOverrideForType(
                                            TrackSelectionOverride(
                                                group.mediaTrackGroup, i,
                                            )
                                        )
                                        .build()
                                refs.gestureHint = "Quality: " +
                                    MediumLater.qualityLabel(
                                        format.width, format.height,
                                        format.bitrate,
                                        format.frameRate,
                                    )
                                refs.showQualityDialog = false
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { refs.showQualityDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }
}

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PlayerSleepDialog(refs: PlayerRefs) {
    if (refs.showSleepDialog) {
        PlayerSheet(
            onDismissRequest = { refs.showSleepDialog = false },
            title = { Text(stringResource(R.string.sleep_timer)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!refs.isLive) {
                        SheetOption(
                            label = "End of this episode",
                            subtitle = "Pause when it finishes; " +
                                "no auto-next",
                            selected = refs.sleepAtEpisodeEnd,
                            icon = Icons.Filled.Bedtime,
                        ) {
                            refs.sleepAtEpisodeEnd = true
                            refs.sleepEndsAt = 0
                            refs.gestureHint = "Sleep at end of episode"
                            refs.showSleepDialog = false
                        }
                    }
                    listOf(15, 30, 45, 60, 90).forEach { mins ->
                        SheetOption(
                            label = "$mins minutes",
                            icon = Icons.Filled.Bedtime,
                        ) {
                            refs.sleepAtEpisodeEnd = false
                            refs.sleepEndsAt = System.currentTimeMillis() + mins * 60_000L
                            refs.gestureHint = "Sleep in ${mins}m"
                            refs.showSleepDialog = false
                        }
                    }
                    if (refs.sleepEndsAt > 0 || refs.sleepAtEpisodeEnd) {
                        SheetOption(label = "Turn off timer") {
                            refs.sleepEndsAt = 0
                            refs.sleepAtEpisodeEnd = false
                            refs.showSleepDialog = false
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { refs.showSleepDialog = false }) { Text(stringResource(R.string.action_close)) }
            },
        )
    }
}

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PlayerEqDialog(refs: PlayerRefs) {
    if (refs.showEqDialog) {
        val presets = remember {
            runCatching {
                val probe = android.media.audiofx.Equalizer(0, refs.player.audioSessionId)
                val names = (0 until probe.numberOfPresets).map {
                    probe.getPresetName(it.toShort())
                }
                probe.release()
                names
            }.getOrDefault(emptyList())
        }
        PlayerSheet(
            onDismissRequest = { refs.showEqDialog = false },
            title = { Text(stringResource(R.string.equalizer)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Sound preset, remembered for every title. " +
                            "Current: ${refs.eqPreset}",
                        style = MaterialTheme.typography.bodySmall,
                        color = NovaColors.TextSecondary,
                    )
                    SheetOption(
                        label = L10n.t("Off"),
                        subtitle = "Original sound",
                        selected = refs.eqPreset == "Off",
                        icon = Icons.Filled.GraphicEq,
                    ) {
                        runCatching { refs.equalizer?.enabled = false }
                        refs.eqPreset = "Off"
                        refs.onPersistAudio("Off", refs.dialogueBoost)
                        refs.showEqDialog = false
                    }
                    SheetOption(
                        label = L10n.t("Dialogue boost"),
                        subtitle = "Louder, clearer voices " +
                            "(remembered)",
                        selected = refs.dialogueBoost,
                        icon = Icons.Filled.VolumeUp,
                    ) {
                        refs.dialogueBoost = !refs.dialogueBoost
                        refs.onPersistAudio(refs.eqPreset, refs.dialogueBoost)
                    }
                    if (presets.isEmpty()) {
                        Text(
                            "No equalizer presets on this device.",
                            color = NovaColors.TextSecondary,
                        )
                    }
                    presets.forEachIndexed { index, name ->
                        SheetOption(
                            label = name,
                            selected = refs.eqPreset == name,
                            icon = Icons.Filled.GraphicEq,
                        ) {
                            runCatching {
                                if (refs.equalizer == null) {
                                    refs.equalizer = android.media.audiofx.Equalizer(
                                        0, refs.player.audioSessionId,
                                    )
                                }
                                refs.equalizer?.usePreset(index.toShort())
                                refs.equalizer?.enabled = true
                                refs.eqPreset = name
                                refs.onPersistAudio(name, refs.dialogueBoost)
                            }.onFailure {
                                refs.gestureHint = "Equalizer unavailable"
                            }
                            refs.showEqDialog = false
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { refs.showEqDialog = false }) { Text(stringResource(R.string.action_close)) }
            },
        )
    }
}
